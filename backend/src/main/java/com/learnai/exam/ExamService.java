package com.learnai.exam;

import com.learnai.course.CourseService;
import com.learnai.progress.CourseValidation;
import com.learnai.progress.ProgressService;
import com.learnai.roadmap.RoadmapService;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Examen de fin de cours. Accès contrôlé comme le cours ({@link CourseService#requireAccessible} : 404 cours
 * inconnu, 403 cours verrouillé) ; un examen réussi valide le cours ({@link ProgressService#validateByExam}),
 * sur le même instantané de roadmap que le contrôle d'accès (2 lectures + 1 écriture).
 */
@Service
public class ExamService {

    /** Score minimal (en %) pour réussir : {@code correct * 100 >= PASS_THRESHOLD_PERCENT * total}. */
    public static final int PASS_THRESHOLD_PERCENT = 75;

    private final ExamCatalog catalog;
    private final RoadmapService roadmapService;
    private final ProgressService progressService;

    public ExamService(ExamCatalog catalog, RoadmapService roadmapService, ProgressService progressService) {
        this.catalog = catalog;
        this.roadmapService = roadmapService;
        this.progressService = progressService;
    }

    public ExamResponse exam(String userId, String courseId) {
        RoadmapService.LearnerRoadmap roadmap = roadmapService.learnerRoadmapForCourse(userId, courseId);
        CourseService.AccessibleCourse access = CourseService.requireAccessible(roadmap.current(), courseId);
        ExamDefinition exam = catalog.find(courseId).orElseThrow(ExamNotFoundException::new);
        return new ExamResponse(courseId, access.course().title(), PASS_THRESHOLD_PERCENT,
                exam.questions().stream()
                        .map(q -> new ExamResponse.QuestionView(q.id(), q.prompt(), q.options()))
                        .toList());
    }

    public ExamResult submit(String userId, String courseId, Map<String, String> answers) {
        RoadmapService.LearnerRoadmap roadmap = roadmapService.learnerRoadmapForCourse(userId, courseId);
        CourseService.requireAccessible(roadmap.current(), courseId);
        ExamDefinition exam = catalog.find(courseId).orElseThrow(ExamNotFoundException::new);
        ExamResult graded = grade(exam, answers);
        if (!graded.passed()) {
            return graded;
        }
        CourseValidation validation = progressService.validateByExam(userId, roadmap, courseId);
        return new ExamResult(graded.courseId(), graded.correct(), graded.total(), graded.scorePercent(),
                graded.passThresholdPercent(), true, graded.corrections(), validation);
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
