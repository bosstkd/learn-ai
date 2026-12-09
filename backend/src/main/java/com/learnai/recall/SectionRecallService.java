package com.learnai.recall;

import com.learnai.user.LearnerTimeZones;
import com.learnai.activity.LearningActivity;
import com.learnai.activity.ActivityKind;
import com.learnai.course.CourseReadingService;
import com.learnai.course.CourseService;
import com.learnai.course.SectionNotFoundException;
import com.learnai.exam.ExamDefinition;
import com.learnai.exam.ExamDefinition.Question;
import com.learnai.exam.ExamResponse;
import com.learnai.exam.RecallBank;
import com.learnai.flashcard.Flashcard;
import com.learnai.flashcard.FlashcardService;
import com.learnai.roadmap.RoadmapService;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.Random;
import java.util.random.RandomGenerator;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Questions de rappel de fin de section (story #56) : rappel actif juste après la lecture. Story #110 : la question
 * vient de la banque de RAPPEL du cours ({@link RecallBank}, SÉPARÉE de l'examen : l'apprenant ne voit avant
 * l'examen aucune question de l'examen), rattachée à la section ({@link Question#section()} ;
 * {@code SectionRecallCoverageTest} exige au moins une question par section des cours livrés). Les options sont
 * MÉLANGÉES à chaque présentation, comme à l'examen.
 * <p>
 * Choix ({@link #choose}, pur) parmi les questions de la section : jamais posées en rappel d'abord (ordre de la
 * banque), puis ratées la dernière fois, puis les moins récemment posées : chaque visite de la section rappelle
 * une autre notion. Chaque réponse est corrigée immédiatement, conservée ({@link SectionRecallAnswer}) et
 * reportée dans la répétition espacée de la flashcard de la question ({@code courseId:recall-<id>},
 * {@link FlashcardService#recordRecall}).
 * <p>
 * Accès : comme le cours (404 cours inconnu, 403 verrouillé ; 1 lecture de structure + 1 de progression), puis
 * 404 {@code Section not found.} ou {@code No recall question for this section.}
 * <p>
 * Story #28 : MINI-QUIZ de {@link #QUIZ_MIN_QUESTIONS} à {@link #QUIZ_MAX_QUESTIONS} questions par section
 * ({@link #quiz}, pur : les premières dans l'ordre de {@link #choose}), chacune corrigée dès sa réponse ; le quiz
 * n'entre jamais dans le score de l'examen (banque séparée, aucune écriture de tentative d'examen). L'apprenant
 * peut le PASSER ({@link #skip}) : choix enregistré ({@link SectionRecallSkip}) ; réponses et choix alimentent
 * {@link #stats}.
 */
@Service
public class SectionRecallService {

    private final RoadmapService roadmaps;
    private final CourseReadingService readings;
    private final RecallBank bank;
    /** Taille du mini-quiz d'une section (story #28) : 2 à 3 questions (toutes si la section en a moins). */
    public static final int QUIZ_MIN_QUESTIONS = 2;
    public static final int QUIZ_MAX_QUESTIONS = 3;

    private final SectionRecallAnswerRepository answers;
    private final SectionRecallSkipRepository skips;
    private final FlashcardService flashcards;
    private final Clock clock;
    private final RandomGenerator random;

    private final LearningActivity activity;
    private final ClosedBookSessions closedBook;

    @Autowired
    public SectionRecallService(RoadmapService roadmaps, CourseReadingService readings, RecallBank bank,
                                SectionRecallAnswerRepository answers, SectionRecallSkipRepository skips,
                                FlashcardService flashcards, Clock clock, LearningActivity activity,
                                ClosedBookSessions closedBook) {
        this(roadmaps, readings, bank, answers, skips, flashcards, clock, new Random(), activity, closedBook);
    }

    SectionRecallService(RoadmapService roadmaps, CourseReadingService readings, RecallBank bank,
                         SectionRecallAnswerRepository answers, SectionRecallSkipRepository skips,
                         FlashcardService flashcards, Clock clock, RandomGenerator random,
                         LearningActivity activity, ClosedBookSessions closedBook) {
        this.activity = activity;
        this.closedBook = closedBook;
        this.roadmaps = roadmaps;
        this.readings = readings;
        this.bank = bank;
        this.answers = answers;
        this.skips = skips;
        this.flashcards = flashcards;
        this.clock = clock;
        this.random = random;
    }

    public RecallQuiz quiz(String userId, String courseId, int order) {
        String title = requireSection(userId, courseId, order);
        List<Question> candidates = candidates(courseId, order);
        List<SectionRecallAnswer> previous = answers.findByUserIdAndCourseIdAndSection(userId, courseId, order);
        List<Question> chosen = quiz(candidates, previous, QUIZ_MAX_QUESTIONS);
        if (chosen.isEmpty()) {
            throw new RecallQuestionNotFoundException();
        }
        List<ExamResponse.QuestionView> views = chosen.stream()
                .map(q -> ExamResponse.QuestionView.of(q, shuffled(q.options(), random))).toList();
        boolean skippedBefore = skips.existsByUserIdAndCourseIdAndSection(userId, courseId, order);
        return new RecallQuiz(courseId, order, title, views, !previous.isEmpty(), skippedBefore, candidates.size(), false);
    }

    /**
     * Story #125 : l'apprenant démarre le rappel « livre fermé » (section masquée dans l'interface). Mêmes 403/404
     * que le quiz. Les réponses suivantes ne comptent « livre fermé » que si la section n'est pas réaffichée.
     */
    public ClosedBookStart start(String userId, String courseId, int order) {
        return start(userId, courseId, order, null);
    }

    /**
     * Story #126 : démarrage depuis l'onglet {@code viewId} ; si la section est encore ouverte dans un autre onglet
     * (ou l'onglet est inconnu), les réponses ne compteront pas « livre fermé ».
     */
    public ClosedBookStart start(String userId, String courseId, int order, String viewId) {
        requireSection(userId, courseId, order);
        ClosedBookSessions.Started started = closedBook.start(userId, courseId, order, viewId);
        return new ClosedBookStart(courseId, order, started.session().startedAt(), started.closedBook(),
                started.openElsewhere());
    }

    /** Story #126 : l'onglet {@code viewId} quitte le cours (aucun contrôle d'accès : supprime seulement sa trace). */
    /** Story #138 : battement de l'onglet (voir {@link ClosedBookSessions#heartbeat}). */
    public void heartbeat(String userId, String courseId, String viewId, int section) {
        closedBook.heartbeat(userId, courseId, viewId, section);
    }

    public void leave(String userId, String courseId, String viewId) {
        closedBook.leave(userId, courseId, viewId);
    }

    /**
     * Quiz passé (story #28) : enregistre les questions laissées sans réponse (400 {@code errors.questionIds} si la
     * liste est vide, 409 si une question n'est pas/plus de la section). Aucun effet sur la répétition espacée.
     */
    public RecallSkip skip(String userId, String courseId, int order, RecallSkipRequest request) {
        if (request == null || request.questionIds() == null || request.questionIds().isEmpty()
                || request.questionIds().stream().anyMatch(id -> id == null || id.isBlank())) {
            throw new InvalidRecallAnswerException("questionIds");
        }
        requireSection(userId, courseId, order);
        java.util.Set<String> known = new java.util.HashSet<>();
        candidates(courseId, order).forEach(q -> known.add(q.id()));
        List<String> ids = request.questionIds().stream().distinct().toList();
        if (!known.containsAll(ids)) {
            throw new StaleRecallQuestionException();
        }
        Instant now = clock.instant();
        skips.save(new SectionRecallSkip(null, userId, courseId, order, ids, now));
        activity.record(userId, ActivityKind.RECALL_SKIP);
        return new RecallSkip(courseId, order, ids, now);
    }

    /** Statistiques des mini-quiz du cours pour l'apprenant (story #28) : mêmes 403/404 que le cours, 2 lectures. */
    public RecallStats stats(String userId, String courseId) {
        CourseService.requireAccessible(roadmaps.roadmapForCourse(userId, courseId), courseId);
        return stats(courseId, readings.localizedSectionTitles(courseId).served(), answers.findByUserIdAndCourseId(userId, courseId),
                skips.findByUserIdAndCourseId(userId, courseId));
    }

    /** Agrégation pure : une ligne par section existante (sections disparues ignorées), dans l'ordre du cours. */
    static RecallStats stats(String courseId, Map<Integer, String> titles, List<SectionRecallAnswer> answered,
                             List<SectionRecallSkip> skipped) {
        SortedMap<Integer, int[]> counts = new TreeMap<>();
        titles.keySet().forEach(k -> counts.put(k, new int[4]));
        for (SectionRecallAnswer a : answered) {
            int[] c = counts.get(a.section());
            if (c != null) {
                c[0]++;
                c[1] += a.correct() ? 1 : 0;
            }
        }
        for (SectionRecallSkip k : skipped) {
            int[] c = counts.get(k.section());
            if (c != null) {
                c[2] += k.questionIds() == null ? 0 : k.questionIds().size();
                c[3]++;
            }
        }
        List<RecallStats.SectionStats> rows = new ArrayList<>();
        int[] total = new int[4];
        counts.forEach((section, c) -> {
            rows.add(new RecallStats.SectionStats(section, titles.get(section), c[0], c[1], c[2], c[3],
                    RecallStats.accuracy(c[0], c[1])));
            for (int i = 0; i < 4; i++) {
                total[i] += c[i];
            }
        });
        return new RecallStats(courseId, rows, new RecallStats.Totals(total[0], total[1], total[2], total[3],
                RecallStats.accuracy(total[0], total[1])));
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
        LearnerTimeZones.parse(timeZone);
        boolean hidden = closedBook.closedBook(userId, courseId, order);
        Instant now = clock.instant();
        answers.save(new SectionRecallAnswer(null, userId, courseId, order, q.id(), given, correct, now, hidden));
        // Story #125 : une bonne réponse « livre ouvert » (section visible ou relue ailleurs) ne prouve pas le
        // rappel : la carte n'avance pas ; une erreur reste reportée (AGAIN).
        String cardId = Flashcard.recallIdOf(courseId, q.id());
        FlashcardService.RecallScheduling review = correct && !hidden
                ? FlashcardService.RecallScheduling.notScheduled(cardId)
                : flashcards.recordRecall(userId, cardId, correct, timeZone);
        activity.record(userId, ActivityKind.RECALL_ANSWER); // story #29 : jour d'apprentissage
        return new RecallResult(courseId, order, q.id(), given, correct, q.expectedAnswer(), q.servedExpectedLabel(),
                q.servedExplanation(), review, hidden);
    }

    /** Story #139 : nombre maximal de questions demandées par {@link #corrections}. */
    public static final int MAX_CORRECTIONS = 20;

    /**
     * Story #139 : textes des corrections des questions {@code questionIds} déjà répondues par l'apprenant dans la
     * section, dans la langue de la requête (après un changement de langue). Mêmes 403/404 que le quiz ; 400
     * {@code errors.ids} si la liste est vide ou dépasse {@link #MAX_CORRECTIONS} ; question inconnue ou jamais
     * répondue : omise. 2 lectures (banque, réponses), aucune écriture.
     */
    public RecallCorrections corrections(String userId, String courseId, int order, List<String> questionIds) {
        List<String> ids = questionIds == null ? List.of()
                : questionIds.stream().filter(id -> id != null && !id.isBlank()).map(String::strip).distinct().toList();
        if (ids.isEmpty() || ids.size() > MAX_CORRECTIONS) {
            throw new InvalidRecallAnswerException("ids");
        }
        requireSection(userId, courseId, order);
        java.util.Set<String> answered = new java.util.HashSet<>();
        answers.findByUserIdAndCourseIdAndSection(userId, courseId, order).forEach(a -> answered.add(a.questionId()));
        Map<String, Question> byId = new HashMap<>();
        candidates(courseId, order).forEach(q -> byId.put(q.id(), q));
        List<RecallCorrections.Correction> corrections = ids.stream()
                .filter(answered::contains).map(byId::get).filter(java.util.Objects::nonNull)
                .map(q -> new RecallCorrections.Correction(q.id(), q.expectedAnswer(), q.servedExpectedLabel(),
                        q.servedExplanation()))
                .toList();
        return new RecallCorrections(courseId, order, corrections);
    }

    /** Contrôle d'accès au cours puis existence de la section ; renvoie son titre. */
    private String requireSection(String userId, String courseId, int order) {
        CourseService.requireAccessible(roadmaps.roadmapForCourse(userId, courseId), courseId);
        String title = readings.localizedSectionTitles(courseId).served().get(order);
        if (title == null) {
            throw new SectionNotFoundException();
        }
        return title;
    }

    private List<Question> candidates(String courseId, int order) {
        return bank.questionsOfSection(courseId, order);
    }

    /** Options dans un ordre aléatoire (Fisher-Yates, générateur fourni : reproductible en test ; pur). */
    static List<ExamDefinition.Option> shuffled(List<ExamDefinition.Option> options, RandomGenerator random) {
        List<ExamDefinition.Option> copy = new ArrayList<>(options);
        for (int i = copy.size() - 1; i > 0; i--) {
            Collections.swap(copy, i, random.nextInt(i + 1));
        }
        return List.copyOf(copy);
    }

    /**
     * Question à poser (pur) : jamais posée (ordre de {@code candidates}), puis ratée à sa dernière réponse, puis
     * la moins récemment posée ; vide si la section n'a aucune question.
     */
    static Optional<Question> choose(List<Question> candidates, List<SectionRecallAnswer> previous) {
        return quiz(candidates, previous, 1).stream().findFirst();
    }

    /**
     * Questions du mini-quiz (story #28, pur) : les {@code max} premières dans l'ordre de {@link #choose} (jamais
     * posées dans l'ordre de la banque, puis ratées la dernière fois, puis les moins récemment posées).
     */
    static List<Question> quiz(List<Question> candidates, List<SectionRecallAnswer> previous, int max) {
        Map<String, SectionRecallAnswer> last = new HashMap<>();
        for (SectionRecallAnswer a : previous) {
            last.merge(a.questionId(), a, (x, y) -> y.answeredAt().isAfter(x.answeredAt()) ? y : x);
        }
        Comparator<Question> order = Comparator
                .<Question>comparingInt(q -> last.containsKey(q.id()) ? 1 : 0)
                .thenComparingInt(q -> last.containsKey(q.id()) && last.get(q.id()).correct() ? 1 : 0)
                .thenComparing(q -> last.containsKey(q.id()) ? last.get(q.id()).answeredAt() : Instant.MIN);
        return candidates.stream().sorted(order).limit(max).toList(); // tri stable : ordre de la banque à égalité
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
