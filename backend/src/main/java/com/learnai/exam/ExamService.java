package com.learnai.exam;

import com.learnai.course.CourseService;
import com.learnai.progress.CourseValidation;
import com.learnai.progress.ProgressService;
import com.learnai.roadmap.RoadmapService;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.random.RandomGenerator;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Examen de fin de cours. Accès contrôlé comme le cours ({@link CourseService#requireAccessible} : 404 cours
 * inconnu, 403 cours verrouillé) ; un examen réussi valide le cours ({@link ProgressService#validateByExam}),
 * sur le même instantané de roadmap que le contrôle d'accès (2 lectures + 1 écriture).
 * <p>
 * Chaque envoi corrigé est conservé ({@link ExamAttempt}, collection {@code exam_attempts}) : historique des
 * scores, statistiques et répétition espacée ({@link ExamHistory}). Les questions ratées à la dernière tentative
 * sont reposées en premier ; l'ordre des questions et des options est mélangé à chaque chargement.
 */
@Service
public class ExamService {

    /** Score minimal (en %) pour réussir : {@code correct * 100 >= PASS_THRESHOLD_PERCENT * total}. */
    public static final int PASS_THRESHOLD_PERCENT = 75;

    private final ExamCatalog catalog;
    private final RoadmapService roadmapService;
    private final ProgressService progressService;
    private final ExamAttemptRepository attempts;
    private final Clock clock;
    private final RandomGenerator random;

    @Autowired
    public ExamService(ExamCatalog catalog, RoadmapService roadmapService, ProgressService progressService,
                       ExamAttemptRepository attempts, Clock clock) {
        this(catalog, roadmapService, progressService, attempts, clock, new Random());
    }

    ExamService(ExamCatalog catalog, RoadmapService roadmapService, ProgressService progressService,
                ExamAttemptRepository attempts, Clock clock, RandomGenerator random) {
        this.catalog = catalog;
        this.roadmapService = roadmapService;
        this.progressService = progressService;
        this.attempts = attempts;
        this.clock = clock;
        this.random = random;
    }

    public ExamResponse exam(String userId, String courseId) {
        RoadmapService.LearnerRoadmap roadmap = roadmapService.learnerRoadmapForCourse(userId, courseId);
        CourseService.AccessibleCourse access = CourseService.requireAccessible(roadmap.current(), courseId);
        ExamDefinition exam = catalog.find(courseId).orElseThrow(ExamNotFoundException::new);
        List<ExamAttempt> previous = attempts.findByUserIdAndCourseIdOrderByAttemptedAtAsc(userId, courseId);
        return new ExamResponse(courseId, access.course().title(), PASS_THRESHOLD_PERCENT,
                presentationOrder(exam.questions(), Set.copyOf(ExamHistory.missedLastTime(previous)), random),
                ExamHistory.of(previous, clock.instant()));
    }

    /** Historique des tentatives de l'apprenant sur l'examen du cours (sans contrôle d'accès : ses propres données). */
    public ExamHistory history(String userId, String courseId) {
        catalog.find(courseId).orElseThrow(ExamNotFoundException::new);
        return ExamHistory.of(attempts.findByUserIdAndCourseIdOrderByAttemptedAtAsc(userId, courseId),
                clock.instant());
    }

    public ExamResult submit(String userId, String courseId, Map<String, String> answers) {
        RoadmapService.LearnerRoadmap roadmap = roadmapService.learnerRoadmapForCourse(userId, courseId);
        CourseService.requireAccessible(roadmap.current(), courseId);
        ExamDefinition exam = catalog.find(courseId).orElseThrow(ExamNotFoundException::new);
        ExamResult graded = grade(exam, answers);
        // Validation d'abord : une tentative réussie n'est enregistrée que si le cours a bien été validé
        // (403 si un nouveau positionnement vient de le verrouiller).
        CourseValidation validation = graded.passed()
                ? progressService.validateByExam(userId, roadmap, courseId) : null;
        Instant now = clock.instant();
        attempts.insert(new ExamAttempt(null, userId, courseId, now, graded.correct(), graded.total(),
                graded.scorePercent(), graded.passed(), graded.corrections().stream()
                        .filter(c -> !c.correct()).map(ExamResult.Correction::questionId).toList()));
        ExamHistory history = ExamHistory.of(attempts.findByUserIdAndCourseIdOrderByAttemptedAtAsc(userId, courseId),
                now);
        return new ExamResult(graded.courseId(), graded.correct(), graded.total(), graded.scorePercent(),
                graded.passThresholdPercent(), graded.passed(), graded.corrections(), validation, history);
    }

    /**
     * Ordre de présentation (fonction pure pour un générateur donné) : questions ratées à la tentative précédente
     * d'abord, puis les autres, chaque groupe mélangé ; options mélangées. Les réponses étant envoyées par
     * identifiant, l'ordre n'a aucun effet sur la correction (aucune option ne doit donc dépendre de sa position,
     * comme « all of the above » : vérifié par {@code ExamQualityTest}).
     */
    static List<ExamResponse.QuestionView> presentationOrder(List<ExamDefinition.Question> questions,
                                                             Set<String> missedFirst, RandomGenerator random) {
        List<ExamDefinition.Question> missed = new ArrayList<>();
        List<ExamDefinition.Question> others = new ArrayList<>();
        questions.forEach(q -> (missedFirst.contains(q.id()) ? missed : others).add(q));
        shuffle(missed, random);
        shuffle(others, random);
        List<ExamResponse.QuestionView> views = new ArrayList<>();
        for (ExamDefinition.Question q : concat(missed, others)) {
            List<ExamDefinition.Option> options = new ArrayList<>(q.options());
            shuffle(options, random);
            views.add(new ExamResponse.QuestionView(q.id(), q.prompt(), List.copyOf(options)));
        }
        return views;
    }

    private static <T> List<T> concat(List<T> first, List<T> second) {
        List<T> all = new ArrayList<>(first);
        all.addAll(second);
        return all;
    }

    /** Fisher-Yates avec le générateur fourni (reproductible en test). */
    private static <T> void shuffle(List<T> list, RandomGenerator random) {
        for (int i = list.size() - 1; i > 0; i--) {
            Collections.swap(list, i, random.nextInt(i + 1));
        }
    }

    /**
     * Correction (fonction pure). Chaque question doit avoir une réponse parmi ses options et aucune question
     * inconnue n'est acceptée.
     *
     * @throws InvalidExamAnswersException réponses manquantes, inconnues ou hors des options
     */
    static ExamResult grade(ExamDefinition exam, Map<String, String> answers) {
        Map<String, String> given = answers == null ? Map.of() : answers;
        Map<String, String> errors = new LinkedHashMap<>();
        List<ExamResult.Correction> corrections = new ArrayList<>();
        int correct = 0;
        for (ExamDefinition.Question q : exam.questions()) {
            String answer = given.get(q.id());
            if (answer == null || q.options().stream().noneMatch(o -> o.id().equals(answer))) {
                errors.put(q.id(), "Please choose one of the options.");
                continue;
            }
            boolean ok = answer.equals(q.correctOptionId());
            correct += ok ? 1 : 0;
            corrections.add(new ExamResult.Correction(q.id(), answer, q.correctOptionId(), ok, q.explanation()));
        }
        for (String id : given.keySet()) {
            if (exam.questions().stream().noneMatch(q -> q.id().equals(id))) {
                errors.put(id, "Unknown question.");
            }
        }
        if (!errors.isEmpty()) {
            throw new InvalidExamAnswersException(errors);
        }
        int total = exam.questions().size();
        boolean passed = correct * 100 >= PASS_THRESHOLD_PERCENT * total;
        return new ExamResult(exam.courseId(), correct, total, correct * 100 / total, PASS_THRESHOLD_PERCENT,
                passed, corrections, null);
    }
}
