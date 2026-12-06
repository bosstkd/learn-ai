package com.learnai.recall;

import com.learnai.course.CourseReadingService;
import com.learnai.course.CourseService;
import com.learnai.course.SectionNotFoundException;
import com.learnai.exam.ExamBank;
import com.learnai.exam.ExamDefinition;
import com.learnai.exam.ExamDefinition.Question;
import com.learnai.exam.ExamResponse;
import com.learnai.flashcard.FlashcardService;
import com.learnai.roadmap.RoadmapService;
import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;

/**
 * Questions de rappel de fin de section (story #56) : rappel actif juste après la lecture. La question est une
 * question de la banque d'examen du cours (lue EN BASE, {@link ExamBank}) RATTACHÉE à la section
 * ({@link Question#section()}, lien vérifié par {@code ExamQualityTest} ; {@code SectionRecallCoverageTest} exige
 * au moins une question par section des cours livrés) : contenu déjà relu, corrigé et expliqué.
 * <p>
 * Choix ({@link #choose}, pur) parmi les questions de la section : jamais posées en rappel d'abord (ordre de la
 * banque), puis ratées la dernière fois, puis les moins récemment posées : chaque visite de la section rappelle
 * une autre notion. Chaque réponse est corrigée immédiatement, conservée ({@link SectionRecallAnswer}) et
 * reportée dans la répétition espacée de la flashcard de la même question
 * ({@link FlashcardService#recordRecall}).
 * <p>
 * Accès : comme le cours (404 cours inconnu, 403 verrouillé ; 1 lecture de structure + 1 de progression), puis
 * 404 {@code Section not found.} ou {@code No recall question for this section.}
 */
@Service
public class SectionRecallService {

    private final RoadmapService roadmaps;
    private final CourseReadingService readings;
    private final ExamBank bank;
    private final SectionRecallAnswerRepository answers;
    private final FlashcardService flashcards;
    private final Clock clock;

    public SectionRecallService(RoadmapService roadmaps, CourseReadingService readings, ExamBank bank,
                                SectionRecallAnswerRepository answers, FlashcardService flashcards, Clock clock) {
        this.roadmaps = roadmaps;
        this.readings = readings;
        this.bank = bank;
        this.answers = answers;
        this.flashcards = flashcards;
        this.clock = clock;
    }

    public RecallQuestion question(String userId, String courseId, int order) {
        String title = requireSection(userId, courseId, order);
        List<Question> candidates = candidates(courseId, order);
        List<SectionRecallAnswer> previous = answers.findByUserIdAndCourseIdAndSection(userId, courseId, order);
        Question q = choose(candidates, previous).orElseThrow(RecallQuestionNotFoundException::new);
        return new RecallQuestion(courseId, order, title, ExamResponse.QuestionView.of(q, q.options()),
                !previous.isEmpty(), candidates.size());
    }

    public RecallResult answer(String userId, String courseId, int order, RecallRequest request, String timeZone) {
        if (request == null || request.questionId() == null || request.questionId().isBlank()) {
            throw new InvalidRecallAnswerException("questionId");
        }
        requireSection(userId, courseId, order);
        Question q = candidates(courseId, order).stream().filter(c -> c.id().equals(request.questionId()))
                .findFirst().orElseThrow(StaleRecallQuestionException::new);
        String given = validAnswer(q, request.answer());
        boolean correct = q.accepts(given);
        Instant now = clock.instant();
        answers.save(new SectionRecallAnswer(null, userId, courseId, order, q.id(), given, correct, now));
        FlashcardService.RecallScheduling review = flashcards.recordRecall(userId, courseId, q.id(), correct, timeZone);
        return new RecallResult(courseId, order, q.id(), given, correct, q.expectedAnswer(), expectedLabel(q),
                q.explanation(), review);
    }

    /** Contrôle d'accès au cours puis existence de la section ; renvoie son titre. */
    private String requireSection(String userId, String courseId, int order) {
        CourseService.requireAccessible(roadmaps.roadmapForCourse(userId, courseId), courseId);
        String title = readings.sectionTitles(courseId).get(order);
        if (title == null) {
            throw new SectionNotFoundException();
        }
        return title;
    }

    private List<Question> candidates(String courseId, int order) {
        return bank.find(courseId).map(exam -> questionsOfSection(exam, order)).orElse(List.of());
    }

    /** Questions de l'examen rattachées à la section {@code order}, dans l'ordre de la banque (pur). */
    static List<Question> questionsOfSection(ExamDefinition exam, int order) {
        return exam.questions().stream().filter(q -> q.section() != null && q.section() == order).toList();
    }

    /**
     * Question à poser (pur) : jamais posée (ordre de {@code candidates}), puis ratée à sa dernière réponse, puis
     * la moins récemment posée ; vide si la section n'a aucune question.
     */
    static Optional<Question> choose(List<Question> candidates, List<SectionRecallAnswer> previous) {
        Map<String, SectionRecallAnswer> last = new HashMap<>();
        for (SectionRecallAnswer a : previous) {
            last.merge(a.questionId(), a, (x, y) -> y.answeredAt().isAfter(x.answeredAt()) ? y : x);
        }
        Comparator<Question> order = Comparator
                .<Question>comparingInt(q -> last.containsKey(q.id()) ? 1 : 0)
                .thenComparingInt(q -> last.containsKey(q.id()) && last.get(q.id()).correct() ? 1 : 0)
                .thenComparing(q -> last.containsKey(q.id()) ? last.get(q.id()).answeredAt() : Instant.MIN);
        return candidates.stream().sorted(order).findFirst(); // tri stable : ordre de la banque à égalité
    }

    /** Réponse utilisable : option existante, ou texte non vide d'au plus {@code MAX_SHORT_ANSWER_LENGTH}. */
    static String validAnswer(Question q, String answer) {
        if (answer == null || answer.isBlank()) {
            throw new InvalidRecallAnswerException("answer");
        }
        if (q.isShortAnswer()) {
            if (answer.length() > ExamDefinition.MAX_SHORT_ANSWER_LENGTH) {
                throw new InvalidRecallAnswerException("answer");
            }
            return answer.trim();
        }
        if (q.options().stream().noneMatch(o -> o.id().equals(answer))) {
            throw new InvalidRecallAnswerException("answer");
        }
        return answer;
    }

    /** Libellé de la bonne réponse (option juste, ou première réponse acceptée). */
    static String expectedLabel(Question q) {
        if (q.isShortAnswer()) {
            return q.expectedAnswer();
        }
        return q.options().stream().filter(o -> o.id().equals(q.correctOptionId())).map(ExamDefinition.Option::label)
                .findFirst().orElse(q.correctOptionId());
    }
}
