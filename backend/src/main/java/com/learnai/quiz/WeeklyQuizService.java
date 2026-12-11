package com.learnai.quiz;

import com.learnai.activity.ActivityKind;
import com.learnai.activity.LearningActivity;
import com.learnai.exam.ExamBank;
import com.learnai.exam.ExamDefinition;
import com.learnai.exam.ExamDefinition.Question;
import com.learnai.exam.ExamResponse;
import com.learnai.flashcard.FlashcardRequeue;
import com.learnai.roadmap.RoadmapResponse;
import com.learnai.roadmap.RoadmapService;
import com.learnai.user.LearnerTimeZones;
import com.learnai.user.LearnerZone;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.random.RandomGenerator;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

/**
 * Story #48 : quiz de rappel HEBDOMADAIRE des anciens modules. Une fois par semaine (lundi, fuseau de l'apprenant),
 * {@link WeeklyQuizPlan#QUESTIONS} questions des banques d'examen EN BASE ({@link ExamBank}) des cours des modules
 * VALIDÉS de la roadmap, d'au moins {@link WeeklyQuizPlan#MIN_MODULES} modules différents (sinon 404
 * {@code WEEKLY_QUIZ_LOCKED}). Le tirage est créé au premier affichage de la semaine et figé
 * ({@link WeeklyQuiz}) ; chaque question est répondue UNE fois (réponse renvoyée de nouveau ensuite, rien réécrit).
 * À la dernière réponse : score par module, et un module sous {@link WeeklyQuizPlan#REVIEW_THRESHOLD_PERCENT} % voit
 * ses flashcards REMISES EN RÉVISION ({@link FlashcardRequeue}), une seule fois (bilan posé sous condition). Chaque
 * réponse compte pour le jour d'apprentissage ({@link ActivityKind#REVIEW_QUIZ_ANSWER}) ; ne compte pas pour les
 * examens.
 */
@Service
public class WeeklyQuizService {

    private final RoadmapService roadmaps;
    private final ExamBank bank;
    private final MongoTemplate mongo;
    private final LearnerTimeZones zones;
    private final FlashcardRequeue requeue;
    private final LearningActivity activity;
    private final Clock clock;
    private final RandomGenerator random;

    @Autowired
    public WeeklyQuizService(RoadmapService roadmaps, ExamBank bank, MongoTemplate mongo, LearnerTimeZones zones,
                             FlashcardRequeue requeue, LearningActivity activity, Clock clock) {
        this(roadmaps, bank, mongo, zones, requeue, activity, clock, new Random());
    }

    WeeklyQuizService(RoadmapService roadmaps, ExamBank bank, MongoTemplate mongo, LearnerTimeZones zones,
                      FlashcardRequeue requeue, LearningActivity activity, Clock clock, RandomGenerator random) {
        this.roadmaps = roadmaps;
        this.bank = bank;
        this.mongo = mongo;
        this.zones = zones;
        this.requeue = requeue;
        this.activity = activity;
        this.clock = clock;
        this.random = random;
    }

    /**
     * État pour le tableau de bord (au plus 1 lecture, aucun tirage) : {@code roadmap} = progression déjà lue.
     */
    public WeeklyQuizStatus status(String userId, RoadmapResponse roadmap, LearnerZone zone) {
        LocalDate week = WeeklyQuizPlan.weekStart(zone.date(clock.instant()));
        int validated = WeeklyQuizPlan.validatedModules(roadmap).size();
        String start = week.toString();
        String next = week.plusWeeks(1).toString();
        if (validated < WeeklyQuizPlan.MIN_MODULES) {
            return new WeeklyQuizStatus(WeeklyQuizStatus.State.LOCKED, start, next, validated,
                    WeeklyQuizPlan.MIN_MODULES, 0, 0, null, 0);
        }
        WeeklyQuiz quiz = mongo.findById(WeeklyQuiz.key(userId, roadmap.id(), start), WeeklyQuiz.class);
        if (quiz == null) {
            return new WeeklyQuizStatus(WeeklyQuizStatus.State.AVAILABLE, start, next, validated,
                    WeeklyQuizPlan.MIN_MODULES, 0, WeeklyQuizPlan.QUESTIONS, null, 0);
        }
        int total = quiz.itemsOrEmpty().size();
        int answered = answeredKeys(quiz).size();
        if (quiz.completedAt() == null) {
            return new WeeklyQuizStatus(WeeklyQuizStatus.State.IN_PROGRESS, start, next, validated,
                    WeeklyQuizPlan.MIN_MODULES, answered, total, null, 0);
        }
        int correct = (int) quiz.answersOrEmpty().stream().filter(WeeklyQuiz.Answer::correct).count();
        int toReview = (int) quiz.modules().stream().filter(WeeklyQuiz.ModuleScore::needsReview).count();
        return new WeeklyQuizStatus(WeeklyQuizStatus.State.COMPLETED, start, next, validated,
                WeeklyQuizPlan.MIN_MODULES, answered, total, WeeklyQuizPlan.percent(correct, answered), toReview);
    }

    /**
     * Quiz de la semaine (créé s'il n'existe pas encore), textes dans la langue de la requête.
     *
     * @throws WeeklyQuizLockedException moins de 2 modules validés avec examen (404)
     */
    public WeeklyQuizView current(String userId, String roadmapId, String timeZone) {
        LearnerTimeZones.parse(timeZone);
        String id = RoadmapService.roadmapIdOrDefault(roadmapId);
        RoadmapResponse roadmap = roadmaps.progressOf(userId, id);
        LearnerZone zone = zones.resolve(userId, timeZone);
        LocalDate week = WeeklyQuizPlan.weekStart(zone.date(clock.instant()));
        String key = WeeklyQuiz.key(userId, id, week.toString());
        WeeklyQuiz quiz = mongo.findById(key, WeeklyQuiz.class);
        if (quiz == null) {
            quiz = create(userId, roadmap, week, zone, key);
        }
        return view(quiz, roadmap, week);
    }

    /**
     * Corrige UNE question du quiz de la semaine ; déjà répondue => correction de la réponse enregistrée.
     *
     * @throws InvalidQuizAnswerException identifiant ou réponse invalides (400)
     * @throws QuizQuestionNotFoundException question absente du quiz (404)
     * @throws WeeklyQuizStaleException pas de quiz cette semaine ou question retirée de la banque (409)
     */
    public WeeklyQuizResult answer(String userId, String roadmapId, String timeZone, ReviewQuizRequest request) {
        if (request == null || request.questionId() == null || request.questionId().isBlank()) {
            throw new InvalidQuizAnswerException("questionId");
        }
        LearnerTimeZones.parse(timeZone);
        String id = RoadmapService.roadmapIdOrDefault(roadmapId);
        LearnerZone zone = zones.resolve(userId, timeZone);
        LocalDate week = WeeklyQuizPlan.weekStart(zone.date(clock.instant()));
        String key = WeeklyQuiz.key(userId, id, week.toString());
        WeeklyQuiz quiz = mongo.findById(key, WeeklyQuiz.class);
        if (quiz == null) {
            throw new WeeklyQuizStaleException();
        }
        WeeklyQuiz.Item item = quiz.itemsOrEmpty().stream().filter(i -> i.key().equals(request.questionId()))
                .findFirst().orElseThrow(QuizQuestionNotFoundException::new);
        Question q = question(item).orElseThrow(WeeklyQuizStaleException::new);
        RoadmapResponse roadmap = roadmaps.progressOf(userId, id);
        Optional<WeeklyQuiz.Answer> previous = answerOf(quiz, item.key());
        if (previous.isPresent()) {
            return result(item, q, previous.get(), quiz, roadmap);
        }
        String given = ReviewQuizService.validAnswer(q, request.answer());
        WeeklyQuiz.Answer answer = new WeeklyQuiz.Answer(item.key(), given, q.accepts(given), clock.instant());
        long written = mongo.updateFirst(Query.query(Criteria.where("_id").is(key).and("answers.key")
                .ne(item.key())), new Update().push("answers", answer), WeeklyQuiz.class).getModifiedCount();
        if (written > 0) {
            activity.record(userId, ActivityKind.REVIEW_QUIZ_ANSWER);
        }
        WeeklyQuiz updated = mongo.findById(key, WeeklyQuiz.class);
        if (updated == null) {
            throw new WeeklyQuizStaleException();
        }
        updated = completeIfDone(updated, roadmap, zone);
        WeeklyQuiz.Answer stored = answerOf(updated, item.key()).orElse(answer);
        return result(item, q, stored, updated, roadmap);
    }

    private WeeklyQuiz create(String userId, RoadmapResponse roadmap, LocalDate week, LearnerZone zone, String key) {
        Map<String, Map<String, List<Question>>> modules = new LinkedHashMap<>();
        for (RoadmapResponse.StepView step : WeeklyQuizPlan.validatedModules(roadmap)) {
            Map<String, List<Question>> courses = new LinkedHashMap<>();
            for (RoadmapResponse.CourseView c : step.courses()) {
                bank.find(c.id()).map(ExamDefinition::questions).filter(qs -> !qs.isEmpty())
                        .ifPresent(qs -> courses.put(c.id(), qs));
            }
            if (!courses.isEmpty()) {
                modules.put(step.id(), courses);
            }
        }
        if (modules.size() < WeeklyQuizPlan.MIN_MODULES) {
            throw new WeeklyQuizLockedException();
        }
        List<WeeklyQuiz.Item> items = new ArrayList<>();
        for (WeeklyQuizPlan.Pick p : WeeklyQuizPlan.draw(modules, WeeklyQuizPlan.QUESTIONS, random)) {
            List<String> options = new ArrayList<>(p.question().options().stream()
                    .map(ExamDefinition.Option::id).toList());
            WeeklyQuizPlan.shuffle(options, random);
            items.add(new WeeklyQuiz.Item(p.courseId() + ":" + p.question().id(), p.stepId(), p.courseId(),
                    p.question().id(), List.copyOf(options)));
        }
        WeeklyQuiz quiz = new WeeklyQuiz(key, userId, roadmap.id(), week.toString(), zone.zone().getId(),
                clock.instant(), items, List.of(), null, null);
        try {
            return mongo.insert(quiz);
        } catch (DuplicateKeyException e) {
            WeeklyQuiz existing = mongo.findById(key, WeeklyQuiz.class);
            if (existing == null) {
                throw e;
            }
            return existing;
        }
    }

    /**
     * Toutes les questions encore servies répondues => bilan posé UNE fois (condition {@code completedAt} absent),
     * puis remise en révision des flashcards des modules sous le seuil et nombre de cartes remises noté.
     */
    private WeeklyQuiz completeIfDone(WeeklyQuiz quiz, RoadmapResponse roadmap, LearnerZone zone) {
        if (quiz.completedAt() != null) {
            return quiz;
        }
        Set<String> answered = answeredKeys(quiz);
        boolean done = quiz.itemsOrEmpty().stream()
                .allMatch(i -> answered.contains(i.key()) || question(i).isEmpty());
        if (!done) {
            return quiz;
        }
        List<WeeklyQuiz.ModuleScore> scores = WeeklyQuizPlan.scores(quiz.itemsOrEmpty(), quiz.answersOrEmpty());
        Instant now = clock.instant();
        WeeklyQuiz claimed = mongo.findAndModify(Query.query(Criteria.where("_id").is(quiz.id())
                        .and("completedAt").is(null)), new Update().set("completedAt", now).set("modules", scores),
                FindAndModifyOptions.options().returnNew(true), WeeklyQuiz.class);
        if (claimed == null) {
            return Optional.ofNullable(mongo.findById(quiz.id(), WeeklyQuiz.class)).orElse(quiz);
        }
        List<WeeklyQuiz.ModuleScore> finalScores = new ArrayList<>();
        boolean requeued = false;
        for (WeeklyQuiz.ModuleScore s : scores) {
            int cards = 0;
            if (s.needsReview()) {
                cards = requeue.requeue(quiz.userId(), courseIdsOf(roadmap, s.stepId()), zone);
                requeued = true;
            }
            finalScores.add(new WeeklyQuiz.ModuleScore(s.stepId(), s.correct(), s.total(), s.percent(),
                    s.needsReview(), cards));
        }
        if (!requeued) {
            return claimed;
        }
        return Optional.ofNullable(mongo.findAndModify(Query.query(Criteria.where("_id").is(quiz.id())),
                new Update().set("modules", finalScores), FindAndModifyOptions.options().returnNew(true),
                WeeklyQuiz.class)).orElse(claimed);
    }

    private WeeklyQuizView view(WeeklyQuiz quiz, RoadmapResponse roadmap, LocalDate week) {
        List<WeeklyQuizView.Question> out = new ArrayList<>();
        for (WeeklyQuiz.Item item : quiz.itemsOrEmpty()) {
            Optional<Question> q = question(item);
            if (q.isEmpty()) {
                continue;
            }
            WeeklyQuizResult correction = answerOf(quiz, item.key())
                    .map(a -> result(item, q.get(), a, quiz, roadmap)).orElse(null);
            out.add(new WeeklyQuizView.Question(item.key(), item.stepId(), stepTitle(roadmap, item.stepId()),
                    item.courseId(), courseTitle(roadmap, item.courseId()),
                    ExamResponse.QuestionView.of(q.get(), ordered(q.get(), item.optionIds())), correction));
        }
        boolean completed = quiz.completedAt() != null;
        return new WeeklyQuizView(quiz.roadmapId(), week.toString(), week.plusWeeks(1).toString(),
                WeeklyQuizPlan.REVIEW_THRESHOLD_PERCENT, out, completed,
                completed ? summary(quiz, roadmap) : null);
    }

    private WeeklyQuizResult result(WeeklyQuiz.Item item, Question q, WeeklyQuiz.Answer a, WeeklyQuiz quiz,
                                    RoadmapResponse roadmap) {
        boolean completed = quiz.completedAt() != null;
        return new WeeklyQuizResult(item.key(), item.courseId(), q.id(), a.answer(), a.correct(), q.expectedAnswer(),
                q.servedExpectedLabel(), q.servedExplanation(), q.section(), completed,
                completed ? summary(quiz, roadmap) : null);
    }

    private static WeeklyQuizSummary summary(WeeklyQuiz quiz, RoadmapResponse roadmap) {
        List<WeeklyQuiz.ModuleScore> scores = quiz.modules() == null ? List.of() : quiz.modules();
        int correct = scores.stream().mapToInt(WeeklyQuiz.ModuleScore::correct).sum();
        int total = scores.stream().mapToInt(WeeklyQuiz.ModuleScore::total).sum();
        List<WeeklyQuizSummary.Module> modules = scores.stream().map(s -> new WeeklyQuizSummary.Module(s.stepId(),
                stepTitle(roadmap, s.stepId()), s.correct(), s.total(), s.percent(), s.needsReview(),
                s.requeuedCards())).toList();
        return new WeeklyQuizSummary(correct, total, WeeklyQuizPlan.percent(correct, total),
                WeeklyQuizPlan.REVIEW_THRESHOLD_PERCENT, modules);
    }

    private Optional<Question> question(WeeklyQuiz.Item item) {
        return bank.find(item.courseId()).flatMap(e -> e.questions().stream()
                .filter(q -> q.id().equals(item.questionId())).findFirst());
    }

    /** Options de la question dans l'ordre tiré (options ajoutées depuis : à la fin ; retirées : ignorées). */
    static List<ExamDefinition.Option> ordered(Question q, List<String> optionIds) {
        List<ExamDefinition.Option> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String id : optionIds == null ? List.<String>of() : optionIds) {
            q.options().stream().filter(o -> o.id().equals(id)).findFirst().ifPresent(o -> {
                out.add(o);
                seen.add(o.id());
            });
        }
        q.options().stream().filter(o -> !seen.contains(o.id())).forEach(out::add);
        return List.copyOf(out);
    }

    private static Optional<WeeklyQuiz.Answer> answerOf(WeeklyQuiz quiz, String key) {
        return quiz.answersOrEmpty().stream().filter(a -> a.key().equals(key)).findFirst();
    }

    private static Set<String> answeredKeys(WeeklyQuiz quiz) {
        Set<String> keys = new HashSet<>();
        quiz.answersOrEmpty().forEach(a -> keys.add(a.key()));
        return keys;
    }

    private static List<String> courseIdsOf(RoadmapResponse roadmap, String stepId) {
        return roadmap.steps().stream().filter(s -> s.id().equals(stepId))
                .flatMap(s -> s.courses().stream()).map(RoadmapResponse.CourseView::id).toList();
    }

    private static String stepTitle(RoadmapResponse roadmap, String stepId) {
        return roadmap.steps().stream().filter(s -> s.id().equals(stepId)).map(RoadmapResponse.StepView::title)
                .findFirst().orElse(null);
    }

    private static String courseTitle(RoadmapResponse roadmap, String courseId) {
        return roadmap.steps().stream().flatMap(s -> s.courses().stream()).filter(c -> c.id().equals(courseId))
                .map(RoadmapResponse.CourseView::title).findFirst().orElse(null);
    }
}
