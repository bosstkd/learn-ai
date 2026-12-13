package com.learnai.quiz;

import com.learnai.activity.ActivityKind;
import com.learnai.activity.LearningActivity;
import com.learnai.exam.ExamBank;
import com.learnai.exam.ExamDefinition;
import com.learnai.exam.ExamDefinition.Question;
import com.learnai.exam.ExamResponse;
import com.learnai.exam.ExamService;
import com.learnai.exam.ExamStatistics;
import com.learnai.roadmap.RoadmapResponse;
import com.learnai.roadmap.RoadmapService;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.random.RandomGenerator;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Story #140 : quiz de révision MIXTE. Questions tirées des banques d'examen EN BASE ({@link ExamBank}) des cours
 * VALIDÉS de la roadmap, alternées d'un cours à l'autre ({@link #draw}), textes servis dans la langue de la requête
 * (énoncés, options, corrections, titres des cours ; repli anglais noté par champ). Correction sur les identifiants
 * seulement (identique en FR/EN, réponses courtes acceptées dans les deux langues). Ne compte pas pour les examens ni
 * pour la répétition espacée ; seule écriture : le jour d'apprentissage ({@link ActivityKind#REVIEW_QUIZ_ANSWER}), sauf correction relue
 * ({@code reread}) après un changement de langue.
 * Story #65 : ouvert à partir de {@link ReviewQuizPlan#MIN_VALIDATED_COURSES} cours validés ; tirage PONDÉRÉ par la
 * moyenne des tentatives d'examen de chaque cours ({@link ExamStatistics#byCourse}, 1 agrégation ; sans tentative =
 * {@link ExamService#PASS_THRESHOLD_PERCENT}) : les cours aux scores les plus faibles fournissent plus de questions.
 * Story #163 : chaque réponse (hors {@code reread}) est aussi notée dans {@link ReviewQuizScores} (dernières réponses
 * par cours) et combinée au score d'examen ({@link ReviewQuizPlan#weightingScore}) : un cours raté au quiz revient
 * plus souvent même si son examen était bon. Aucune écriture de progression : le statut des cours ne change jamais.
 */
@Service
public class ReviewQuizService {

    public static final int DEFAULT_QUESTIONS = 10;
    public static final int MAX_QUESTIONS = 20;

    private final RoadmapService roadmaps;
    private final ExamBank bank;
    private final LearningActivity activity;
    private final ExamStatistics statistics;
    private final ReviewQuizScores scores;
    private final RandomGenerator random;

    @Autowired
    public ReviewQuizService(RoadmapService roadmaps, ExamBank bank, LearningActivity activity,
                             ExamStatistics statistics, ReviewQuizScores scores) {
        this(roadmaps, bank, activity, statistics, scores, new Random());
    }

    ReviewQuizService(RoadmapService roadmaps, ExamBank bank, LearningActivity activity, ExamStatistics statistics,
                      ReviewQuizScores scores, RandomGenerator random) {
        this.roadmaps = roadmaps;
        this.bank = bank;
        this.activity = activity;
        this.statistics = statistics;
        this.scores = scores;
        this.random = random;
    }

    /**
     * @param count nombre de questions voulu (absent = {@link #DEFAULT_QUESTIONS}, borné à 1..{@link #MAX_QUESTIONS})
     * @throws EmptyReviewQuizException moins de {@link ReviewQuizPlan#MIN_VALIDATED_COURSES} cours validés avec examen (404)
     */
    public ReviewQuiz quiz(String userId, String roadmapId, Integer count) {
        String id = RoadmapService.roadmapIdOrDefault(roadmapId);
        RoadmapResponse roadmap = roadmaps.progressOf(userId, id);
        List<String> validated = RoadmapService.validatedCourseIds(roadmap);
        Map<String, List<Question>> banks = new LinkedHashMap<>();
        for (String courseId : validated) {
            bank.find(courseId).map(ExamDefinition::questions).filter(q -> !q.isEmpty())
                    .ifPresent(q -> banks.put(courseId, q));
        }
        if (banks.size() < ReviewQuizPlan.MIN_VALIDATED_COURSES) {
            throw new EmptyReviewQuizException();
        }
        Map<String, Integer> examScores = new HashMap<>();
        statistics.byCourse(userId, banks.keySet()).stream().filter(c -> c.attempts() > 0)
                .forEach(c -> examScores.put(c.courseId(), c.averageScorePercent()));
        Map<String, ReviewQuizScore> quizScores = scores.of(userId, banks.keySet());
        Map<String, Integer> weightedScores = new HashMap<>();
        banks.keySet().forEach(c -> {
            ReviewQuizScore s = quizScores.get(c);
            weightedScores.put(c, ReviewQuizPlan.weightingScore(examScores.get(c), ExamService.PASS_THRESHOLD_PERCENT,
                    s == null ? 0 : s.correct(), s == null ? 0 : s.answered()));
        });
        int wanted = count == null ? DEFAULT_QUESTIONS : Math.max(1, Math.min(MAX_QUESTIONS, count));
        List<ReviewQuizPlan.Pick> picks = ReviewQuizPlan.draw(banks, weightedScores, wanted, random);
        List<ReviewQuiz.QuizQuestion> questions = picks.stream()
                .map(p -> view(roadmap, p.courseId(), p.question(), shuffled(p.question().options(), random)))
                .toList();
        Map<String, Integer> perCourse = new LinkedHashMap<>();
        picks.forEach(p -> perCourse.merge(p.courseId(), 1, Integer::sum));
        List<ReviewQuiz.Theme> themes = validated.stream().filter(perCourse::containsKey)
                .map(c -> theme(c, courseTitle(roadmap, c), examScores.get(c), perCourse.get(c), quizScores.get(c),
                        weightedScores.get(c)))
                .toList();
        return new ReviewQuiz(id, validated.size(), questions, false, themes, ReviewQuizPlan.MIN_VALIDATED_COURSES,
                ReviewQuizPlan.REVIEW_THRESHOLD_PERCENT);
    }

    /** Textes des questions {@code ids} (au plus {@link #MAX_QUESTIONS}) dans la langue de la requête ; rien écrit. */
    public ReviewQuizTexts texts(String userId, String roadmapId, List<String> ids) {
        String id = RoadmapService.roadmapIdOrDefault(roadmapId);
        List<String> wanted = ids == null ? List.of()
                : ids.stream().filter(s -> s != null && !s.isBlank()).distinct().limit(MAX_QUESTIONS).toList();
        if (wanted.isEmpty()) {
            return new ReviewQuizTexts(id, List.of());
        }
        RoadmapResponse roadmap = roadmaps.progressOf(userId, id);
        Set<String> validated = new HashSet<>(RoadmapService.validatedCourseIds(roadmap));
        List<ReviewQuiz.QuizQuestion> out = new ArrayList<>();
        for (String key : wanted) {
            parse(key).filter(k -> validated.contains(k[0])).flatMap(k -> question(k[0], k[1]))
                    .ifPresent(q -> out.add(view(roadmap, courseOf(key), q, q.options())));
        }
        return new ReviewQuizTexts(id, out);
    }

    /**
     * Corrige UNE question.
     *
     * @throws InvalidQuizAnswerException identifiant ou réponse absents/invalides (400)
     * @throws QuizQuestionNotFoundException question inconnue ou cours non validé (404)
     */
    public ReviewQuizResult answer(String userId, ReviewQuizRequest request) {
        if (request == null || request.questionId() == null || request.questionId().isBlank()) {
            throw new InvalidQuizAnswerException("questionId");
        }
        String[] key = parse(request.questionId()).orElseThrow(QuizQuestionNotFoundException::new);
        RoadmapResponse roadmap = roadmaps.roadmapForCourse(userId, key[0]);
        if (!RoadmapService.validatedCourseIds(roadmap).contains(key[0])) {
            throw new QuizQuestionNotFoundException();
        }
        Question q = question(key[0], key[1]).orElseThrow(QuizQuestionNotFoundException::new);
        String given = validAnswer(q, request.answer());
        boolean correct = q.accepts(given);
        if (!request.isReread()) {
            activity.record(userId, ActivityKind.REVIEW_QUIZ_ANSWER);
            scores.record(userId, key[0], correct);
        }
        return new ReviewQuizResult(request.questionId(), key[0], q.id(), given, correct, q.expectedAnswer(),
                q.servedExpectedLabel(), q.servedExplanation(), q.section());
    }

    private static ReviewQuiz.Theme theme(String courseId, String title, Integer examScore, int questions,
                                          ReviewQuizScore quiz, int weighting) {
        Integer quizPercent = quiz == null || quiz.answered() == 0 ? null
                : (int) Math.round(quiz.correct() * 100.0 / quiz.answered());
        return new ReviewQuiz.Theme(courseId, title, examScore, questions, quizPercent,
                quiz == null ? 0 : quiz.answered(), weighting);
    }

    private Optional<Question> question(String courseId, String questionId) {
        return bank.find(courseId).flatMap(e -> e.questions().stream().filter(q -> q.id().equals(questionId))
                .findFirst());
    }

    private static ReviewQuiz.QuizQuestion view(RoadmapResponse roadmap, String courseId, Question q,
                                                List<ExamDefinition.Option> options) {
        return new ReviewQuiz.QuizQuestion(courseId + ":" + q.id(), courseId, courseTitle(roadmap, courseId),
                ExamResponse.QuestionView.of(q, options));
    }

    private static String courseOf(String key) {
        return key.substring(0, key.indexOf(':'));
    }

    /** {@code courseId:questionId} => [courseId, questionId], vide si mal formé. */
    static Optional<String[]> parse(String key) {
        int sep = key == null ? -1 : key.indexOf(':');
        if (sep <= 0 || sep == key.length() - 1) {
            return Optional.empty();
        }
        return Optional.of(new String[] {key.substring(0, sep), key.substring(sep + 1)});
    }

    static String validAnswer(Question q, String answer) {
        if (answer == null || answer.isBlank()) {
            throw new InvalidQuizAnswerException("answer");
        }
        if (q.isShortAnswer()) {
            if (answer.length() > ExamDefinition.MAX_SHORT_ANSWER_LENGTH) {
                throw new InvalidQuizAnswerException("answer");
            }
            return answer.trim();
        }
        if (q.options().stream().noneMatch(o -> o.id().equals(answer))) {
            throw new InvalidQuizAnswerException("answer");
        }
        return answer;
    }

    private static String courseTitle(RoadmapResponse roadmap, String courseId) {
        return roadmap.steps().stream().flatMap(s -> s.courses().stream()).filter(c -> c.id().equals(courseId))
                .map(RoadmapResponse.CourseView::title).findFirst().orElse(null);
    }

    private static List<ExamDefinition.Option> shuffled(List<ExamDefinition.Option> options, RandomGenerator random) {
        List<ExamDefinition.Option> copy = new ArrayList<>(options);
        ReviewQuizPlan.shuffle(copy, random);
        return List.copyOf(copy);
    }
}
