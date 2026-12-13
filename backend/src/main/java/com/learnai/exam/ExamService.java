package com.learnai.exam;

import com.learnai.error.FieldErrors;
import com.learnai.error.ErrorCode;
import com.learnai.activity.LearningActivity;
import com.learnai.activity.ActivityKind;
import com.learnai.activity.StudySource;
import com.learnai.activity.StudyTime;
import com.learnai.course.CourseReadingService;
import com.learnai.course.CourseReviews;
import com.learnai.course.CourseService;
import com.learnai.progress.CourseValidation;
import com.learnai.progress.ProgressService;
import com.learnai.roadmap.RoadmapService;
import com.learnai.roadmap.Status;
import com.learnai.user.LearnerTimeZones;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.random.RandomGenerator;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

/**
 * Examen de fin de cours. Accès contrôlé comme le cours ({@link CourseService#requireAccessible} : 404 cours
 * inconnu, 403 cours verrouillé) puis, tant que le cours n'est pas validé, 403 si une section n'a pas été lue
 * ({@link CourseReadingService#requireAllRead}, story #22 ; l'envoi n'a pas à le revérifier : il exige un tirage,
 * qui n'est fait qu'après ce contrôle, et une lecture n'est jamais retirée) ; un examen réussi valide le cours ({@link ProgressService#validateByExam}),
 * sur le même instantané de roadmap que le contrôle d'accès (2 lectures + 1 écriture).
 * <p>
 * Banque de questions LUE EN BASE ({@link ExamBank}, collection {@code exam_questions}, écrite au démarrage depuis
 * les fichiers d'examen par {@link ExamBankSeeder}) ; chaque chargement TIRE {@link ExamDefinition#questionsPerAttempt()} questions
 * ({@link #draw}) : story #42, celles de la dernière tentative en dernier (questions différentes quand la banque le
 * permet) ; avant elles, les ratées lors de leur dernier passage, puis les jamais posées, puis les moins récemment
 * posées. Le tirage est conservé ({@link ExamDraw}, collection {@code exam_draws}) : l'envoi
 * doit répondre exactement à ces questions (sinon 409 {@link StaleExamException}), et il est oublié après la
 * correction.
 * <p>
 * Chaque envoi corrigé est conservé ({@link ExamAttempt}, collection {@code exam_attempts}) : historique des
 * scores, statistiques et répétition espacée ({@link ExamHistory}) ; l'échéance de révision qui en découle est
 * enregistrée à part ({@link ExamReviewSchedules}) pour que la roadmap n'ait pas à relire les tentatives. L'ordre des questions tirées et de leurs
 * options est mélangé à chaque chargement.
 * <p>
 * Délai après un échec (story #23) : tant que la dernière tentative est un échec datant de moins de
 * {@code app.exams.retry-delay} (env {@code EXAM_RETRY_DELAY}, défaut PT30M, story #42), le chargement ET l'envoi sont
 * refusés (429 {@link ExamRetryTooSoonException}, aucun tirage ni tentative enregistrés).
 */
@Service
public class ExamService {

    /** Score minimal (en %) pour réussir (story #23 : 80 %, soit 4 bonnes réponses sur 5) : {@code correct * 100 >= PASS_THRESHOLD_PERCENT * total}. */
    public static final int PASS_THRESHOLD_PERCENT = 80;

    /**
     * Story #54 : un module est validé lorsque tous ses examens de cours ont un score >= 70 %. Avec
     * {@link ExamDefinition#QUESTIONS_PER_ATTEMPT} = 5 questions, réussir à 70 % ou à {@link #PASS_THRESHOLD_PERCENT}
     * revient au même (4/5) : vérifié par {@code ExamServiceTest} ; changer le nombre de questions par tentative
     * oblige à trancher entre les deux règles.
     */
    public static final int MODULE_VALIDATION_MIN_SCORE_PERCENT = 70;

    /** Réussite d'une tentative ({@code correct} bonnes réponses sur {@code total}), fonction pure. */
    public static boolean passes(int correct, int total) {
        return total > 0 && correct * 100 >= PASS_THRESHOLD_PERCENT * total;
    }

    private final ExamBank bank;
    private final RoadmapService roadmapService;
    private final ProgressService progressService;
    private final ExamAttemptRepository attempts;
    private final ExamDrawRepository draws;
    private final ExamReviewSchedules schedules;
    private final CourseReadingService readings;
    private final CourseReviews reviews;
    private volatile Clock clock;
    private final RandomGenerator random;
    private final Duration retryDelay;
    private final LearningActivity activity;
    private StudyTime studyTime;
    private ExamQuestionRevisionRepository revisions;

    /** Story #63 : temps d'examen le plus long crédité pour une tentative (tirage ancien = page laissée ouverte). */
    public static final Duration MAX_EXAM_STUDY_TIME = Duration.ofMinutes(30);
    private final ApplicationEventPublisher events;

    @Autowired
    public ExamService(ExamBank bank, RoadmapService roadmapService, ProgressService progressService,
                       ExamAttemptRepository attempts, ExamDrawRepository draws, ExamReviewSchedules schedules,
                       CourseReadingService readings, CourseReviews reviews, Clock clock,
                       @Value("${app.exams.retry-delay:PT30M}") Duration retryDelay, LearningActivity activity,
                       ApplicationEventPublisher events) {
        this(bank, roadmapService, progressService, attempts, draws, schedules, readings, reviews, clock,
                new Random(), retryDelay, activity, events);
    }

    /**
     * Story #145 : remplace l'horloge du service (tests : délai après échec vérifié à la SECONDE près, sans dépendre
     * du temps réel écoulé entre deux requêtes) ; renvoie la précédente pour la rétablir.
     */
    Clock useClock(Clock newClock) {
        if (newClock == null) {
            throw new IllegalArgumentException("clock");
        }
        Clock previous = clock;
        clock = newClock;
        return previous;
    }

    ExamService(ExamBank bank, RoadmapService roadmapService, ProgressService progressService,
                ExamAttemptRepository attempts, ExamDrawRepository draws, ExamReviewSchedules schedules,
                CourseReadingService readings, CourseReviews reviews, Clock clock, RandomGenerator random,
                Duration retryDelay, LearningActivity activity, ApplicationEventPublisher events) {
        this.activity = activity;
        this.events = events == null ? event -> { } : events;
        if (retryDelay == null || retryDelay.isNegative()) {
            throw new IllegalArgumentException("app.exams.retry-delay must be zero or positive");
        }
        this.retryDelay = retryDelay;
        this.bank = bank;
        this.roadmapService = roadmapService;
        this.progressService = progressService;
        this.attempts = attempts;
        this.draws = draws;
        this.schedules = schedules;
        this.readings = readings;
        this.reviews = reviews;
        this.clock = clock;
        this.random = random;
    }

    public ExamResponse exam(String userId, String courseId) {
        RoadmapService.LearnerRoadmap roadmap = roadmapService.learnerRoadmapForCourse(userId, courseId);
        CourseService.AccessibleCourse access = CourseService.requireAccessible(roadmap.current(), courseId);
        ExamDefinition exam = bank.find(courseId).orElseThrow(ExamNotFoundException::new);
        // Story #22 : examen accessible une fois toutes les sections lues ; un cours déjà validé (examen ou
        // positionnement) reste accessible pour les révisions espacées.
        if (access.course().status() != Status.VALIDATED) {
            readings.requireAllRead(userId, courseId);
        }
        List<ExamAttempt> previous = attempts.findByUserIdAndCourseIdOrderByAttemptedAtAsc(userId, courseId);
        Instant now = clock.instant();
        ExamHistory history = requireRetryAllowed(previous, now);
        // Story #100 : une question renommée depuis une tentative garde sa priorité (ratée, déjà posée).
        List<ExamAttempt> asked = withCurrentIds(previous, exam);
        List<ExamDefinition.Question> drawn = draw(exam.questions(), asked, exam.questionsPerAttempt(), random);
        List<ExamResponse.QuestionView> questions = presentationOrder(drawn, missedBefore(asked), random);
        draws.save(new ExamDraw(ExamDraw.key(userId, courseId), userId, courseId,
                questions.stream().map(ExamResponse.QuestionView::id).toList(), now));
        Set<String> lastTime = askedLastTime(asked);
        Set<String> missedLast = ExamHistory.missedLastTime(asked);
        // Story #125 : questions ratées à la dernière tentative reposées tout de suite (rappel actif) ; les
        // autres questions de la dernière tentative ne reviennent que si la banque ne permet pas de les éviter.
        int recalled = (int) drawn.stream().filter(q -> missedLast.contains(q.id())).count();
        int repeated = (int) drawn.stream()
                .filter(q -> lastTime.contains(q.id()) && !missedLast.contains(q.id())).count();
        return new ExamResponse(courseId, access.course().title(), PASS_THRESHOLD_PERCENT, questions,
                history, exam.questions().size(), repeated, recalled);
    }

    /**
     * Story #130 : textes du tirage EN COURS dans la langue du contenu de la requête, SANS nouveau tirage (langue
     * changée entre le chargement et l'envoi) : mêmes identifiants, questions dans l'ordre du tirage, options dans
     * l'ordre du fichier (le client garde son ordre et ne remplace que les textes). Rien écrit ; le score ne dépend
     * que des identifiants. Mêmes 403/404 que l'examen ; 409 {@link StaleExamException} sans tirage en cours.
     */
    public ExamResponse currentDraw(String userId, String courseId) {
        RoadmapService.LearnerRoadmap roadmap = roadmapService.learnerRoadmapForCourse(userId, courseId);
        CourseService.AccessibleCourse access = CourseService.requireAccessible(roadmap.current(), courseId);
        ExamDefinition exam = bank.find(courseId).orElseThrow(ExamNotFoundException::new);
        ExamDraw drawn = draws.findById(ExamDraw.key(userId, courseId)).orElseThrow(StaleExamException::new);
        Map<String, ExamDefinition.Question> byId = new HashMap<>();
        exam.questions().forEach(q -> byId.put(q.id(), q));
        List<ExamResponse.QuestionView> questions = new ArrayList<>();
        for (String id : drawn.questionIds()) {
            ExamDefinition.Question q = byId.get(id);
            if (q == null) {
                throw new StaleExamException();
            }
            questions.add(ExamResponse.QuestionView.of(q, q.options()));
        }
        ExamHistory history = ExamHistory.of(attempts.findByUserIdAndCourseIdOrderByAttemptedAtAsc(userId, courseId),
                clock.instant(), retryDelay);
        return new ExamResponse(courseId, access.course().title(), PASS_THRESHOLD_PERCENT, questions, history,
                exam.questions().size());
    }

    /** Historique des tentatives ; 429 si la dernière est un échec trop récent (story #23). */
    private ExamHistory requireRetryAllowed(List<ExamAttempt> previous, Instant now) {
        ExamHistory history = ExamHistory.of(previous, now, retryDelay);
        if (history.retryAvailableAt() != null) {
            throw new ExamRetryTooSoonException(history.retryAvailableAt(), now);
        }
        return history;
    }

    /** Historique des tentatives de l'apprenant sur l'examen du cours (sans contrôle d'accès : ses propres données). */
    public ExamHistory history(String userId, String courseId) {
        bank.find(courseId).orElseThrow(ExamNotFoundException::new);
        return ExamHistory.of(attempts.findByUserIdAndCourseIdOrderByAttemptedAtAsc(userId, courseId),
                clock.instant(), retryDelay);
    }

    public ExamResult submit(String userId, String courseId, Map<String, String> answers) {
        return submit(userId, courseId, answers, null);
    }

    /**
     * Comme {@link #submit(String, String, Map)} ; story #112 : {@code timeZone} (en-tête {@code X-Time-Zone},
     * null = inconnu, invalide => 400 avant toute écriture) sert à programmer les flashcards des questions posées
     * ({@link ExamAnswered}).
     */
    public ExamResult submit(String userId, String courseId, Map<String, String> answers, String timeZone) {
        LearnerTimeZones.parse(timeZone);
        RoadmapService.LearnerRoadmap roadmap = roadmapService.learnerRoadmapForCourse(userId, courseId);
        CourseService.requireAccessible(roadmap.current(), courseId);
        ExamDefinition exam = bank.find(courseId).orElseThrow(ExamNotFoundException::new);
        ExamDraw drawn = draws.findById(ExamDraw.key(userId, courseId)).orElseThrow(StaleExamException::new);
        // Envoi concurrent d'un même tirage (deux onglets) : le second arrive après l'échec du premier.
        requireRetryAllowed(attempts.findByUserIdAndCourseIdOrderByAttemptedAtAsc(userId, courseId),
                clock.instant());
        // Story #39 : titres des sections du cours, pour renvoyer chaque question vers la section à relire.
        // Story #128 : titres affichés dans la langue du contenu, relecture vérifiée sur les titres anglais.
        CourseReadingService.SectionTitles sectionTitles = readings.localizedSectionTitles(courseId);
        Map<Integer, String> englishTitles = sectionTitles.english();
        ExamResult graded = grade(exam, drawn.questionIds(), answers, sectionTitles.served(),
                (q, order, title) -> reviews.sectionLinkConfirmed(courseId, q.id(), q.prompt(), order,
                        englishTitles.get(order)));
        // Validation d'abord : une tentative réussie n'est enregistrée que si le cours a bien été validé
        // (403 si un nouveau positionnement vient de le verrouiller).
        CourseValidation validation = graded.passed()
                ? progressService.validateByExam(userId, roadmap, courseId) : null;
        Instant now = clock.instant();
        attempts.insert(new ExamAttempt(null, userId, courseId, now, graded.correct(), graded.total(),
                graded.scorePercent(), graded.passed(), graded.corrections().stream()
                        .filter(c -> !c.correct()).map(ExamResult.Correction::questionId).toList(),
                List.copyOf(drawn.questionIds()), givenAnswers(graded.corrections()),
                askedQuestions(exam, drawn.questionIds())));
        draws.deleteByIdAndDrawnAt(drawn.id(), drawn.drawnAt());
        // Story #112 : les questions posées programment leurs flashcards (révision, pas nouvelle carte).
        Map<String, Boolean> answered = new LinkedHashMap<>();
        graded.corrections().forEach(c -> answered.put(c.questionId(), c.correct()));
        events.publishEvent(new ExamAnswered(userId, courseId, answered, timeZone));
        activity.record(userId, ActivityKind.EXAM_ATTEMPT); // story #29 : jour d'apprentissage
        if (studyTime != null) { // story #63 : temps de l'examen = tirage -> correction, plafonné
            studyTime.credit(userId, StudySource.EXAM, courseId, examDuration(drawn.drawnAt(), now));
        }
        ExamHistory history = ExamHistory.of(attempts.findByUserIdAndCourseIdOrderByAttemptedAtAsc(userId, courseId),
                now, retryDelay);
        // Échéance de révision lue par la roadmap (état dérivé des tentatives, recalculé en entier).
        schedules.record(userId, courseId, history);
        return new ExamResult(graded.courseId(), graded.correct(), graded.total(), graded.scorePercent(),
                graded.passThresholdPercent(), graded.passed(), graded.corrections(), validation, history);
    }

    /**
     * Story #64 : copie figée (format fichier) des questions posées, dans l'ordre du tirage : une modification
     * ultérieure de la banque (cours publié modifié par un administrateur) ne change pas la correction réaffichée.
     */
    static List<ExamAdminRequests.AdminQuestion> askedQuestions(ExamDefinition exam, List<String> asked) {
        Map<String, ExamDefinition.Question> byId = new HashMap<>();
        exam.questions().forEach(q -> byId.put(q.id(), q));
        return asked.stream().map(byId::get).filter(java.util.Objects::nonNull)
                .map(ExamAdminRequests.AdminQuestion::of).toList();
    }

    /** Réponses données (telles que corrigées : texte tapé sans espaces de bord), dans l'ordre de correction. */
    static List<ExamAttempt.GivenAnswer> givenAnswers(List<ExamResult.Correction> corrections) {
        return corrections.stream().map(c -> new ExamAttempt.GivenAnswer(c.questionId(), c.answer())).toList();
    }

    /**
     * Story #113 : correction de la DERNIÈRE tentative, reconstituée côté serveur à partir des réponses enregistrées
     * dans {@code exam_attempts} (lien ouvert dans un autre onglet, navigateur rouvert). Score, total et réussite
     * = ceux ENREGISTRÉS ; story #64 : questions, bonnes réponses et explications = COPIE FIGÉE de la tentative
     * (modifications ultérieures de la banque sans effet ; titres de section = cours actuel) ; tentative antérieure
     * sans copie : contenu ACTUEL de la banque (question renommée suivie par {@code formerIds}, retirée omise). Pas de nouveau tirage, rien
     * écrit ; mêmes 403/404 que l'examen (cours verrouillé, inconnu, sans examen).
     *
     * @throws ExamCorrectionNotFoundException aucune tentative, ou dernière tentative antérieure à la story #113
     */
    public LatestExamCorrection latestCorrection(String userId, String courseId) {
        RoadmapService.LearnerRoadmap roadmap = roadmapService.learnerRoadmapForCourse(userId, courseId);
        CourseService.AccessibleCourse access = CourseService.requireAccessible(roadmap.current(), courseId);
        ExamDefinition exam = bank.find(courseId).orElseThrow(ExamNotFoundException::new);
        List<ExamAttempt> all = attempts.findByUserIdAndCourseIdOrderByAttemptedAtAsc(userId, courseId);
        if (all.isEmpty() || all.get(all.size() - 1).answers() == null) {
            throw new ExamCorrectionNotFoundException();
        }
        ExamAttempt recorded = all.get(all.size() - 1);
        // Story #64 : tentative avec copie figée => corrigée telle qu'elle a été posée (identifiants d'alors).
        // Story #157 : sans copie, questions reconstituées depuis le journal des versions (sinon banque actuelle).
        ExamAttemptReconstruction.Result rebuilt = ExamAttemptReconstruction.reconstruct(recorded, exam,
                recorded.askedQuestions() != null || revisions == null ? List.of()
                        : revisions.findByQuestionKeyIn(ExamAttemptReconstruction.questionKeys(recorded)));
        ExamAttempt last = rebuilt.attempt();
        CourseReadingService.SectionTitles sectionTitles = readings.localizedSectionTitles(courseId);
        Map<Integer, String> englishTitles = sectionTitles.english();
        List<ExamResult.Correction> corrections = replay(exam, last, sectionTitles.served(),
                (q, order, title) -> reviews.sectionLinkConfirmed(courseId, q.id(), q.prompt(), order,
                        englishTitles.get(order)));
        Map<String, ExamDefinition.Question> byId = new HashMap<>();
        questionsOf(exam, last).forEach(q -> byId.put(q.id(), q));
        List<ExamResponse.QuestionView> questions = corrections.stream()
                .map(c -> byId.get(c.questionId())).map(q -> ExamResponse.QuestionView.of(q, q.options())).toList();
        Map<String, String> answers = new LinkedHashMap<>();
        corrections.forEach(c -> answers.put(c.questionId(), c.answer() == null ? "" : c.answer()));
        ExamHistory history = ExamHistory.of(all, clock.instant(), retryDelay);
        ExamResult result = new ExamResult(courseId, last.correct(), last.total(), last.scorePercent(),
                PASS_THRESHOLD_PERCENT, last.passed(), corrections, null, history);
        return new LatestExamCorrection(new ExamResponse(courseId, access.course().title(), PASS_THRESHOLD_PERCENT,
                questions, history, exam.questions().size()), answers, result, last.attemptedAt(), rebuilt.source());
    }

    /**
     * Correction (pure) d'une tentative ENREGISTRÉE avec sa copie figée des questions (story #64), sinon le contenu
     * actuel de la banque : une correction par
     * question posée encore présente, dans l'ordre de présentation ; une réponse devenue invalide (option retirée)
     * est simplement fausse (jamais d'erreur 400 : la tentative est déjà corrigée et notée).
     */
    static List<ExamResult.Correction> replay(ExamDefinition exam, ExamAttempt attempt,
                                              Map<Integer, String> sectionTitles,
                                              ExamResult.LinkConfirmations confirmations) {
        Map<String, ExamDefinition.Question> bank = new LinkedHashMap<>();
        questionsOf(exam, attempt).forEach(q -> bank.put(q.id(), q));
        Map<String, String> given = attempt.answersById();
        List<String> asked = attempt.questionIds() != null ? attempt.questionIds() : List.copyOf(given.keySet());
        List<ExamResult.Correction> corrections = new ArrayList<>();
        for (String id : new LinkedHashSet<>(asked)) {
            ExamDefinition.Question q = bank.get(id);
            if (q == null) {
                continue;
            }
            String answer = given.get(id);
            ExamResult.SectionLink section = q.section() != null && sectionTitles.containsKey(q.section())
                    ? new ExamResult.SectionLink(q.section(), sectionTitles.get(q.section()),
                            confirmations.confirmed(q, q.section(), sectionTitles.get(q.section()))) : null;
            corrections.add(new ExamResult.Correction(q.id(), answer, q.correctOptionId(), q.accepts(answer),
                    q.servedExplanation(), q.isShortAnswer() ? q.servedExpectedAnswer() : null, section));
        }
        return corrections;
    }

    /**
     * Questions servant à recorriger une tentative : sa copie figée si elle en a une (story #64), sinon la banque
     * actuelle (tentative antérieure).
     */
    static List<ExamDefinition.Question> questionsOf(ExamDefinition exam, ExamAttempt attempt) {
        return attempt.askedQuestions() != null ? attempt.questionsAsAsked() : exam.questions();
    }

    /** Tentatives dont les questions renommées depuis portent leur identifiant actuel (pur, story #100). */
    static List<ExamAttempt> withCurrentIds(List<ExamAttempt> attempts, ExamDefinition exam) {
        Map<String, String> current = exam.currentIdsByFormerId();
        return current.isEmpty() ? attempts : attempts.stream().map(a -> a.withCurrentIds(current)).toList();
    }

    /**
     * Tirage (fonction pure pour un générateur donné) de {@code count} questions de la banque. Story #125 : RAPPEL
     * ACTIF IMMÉDIAT : les questions ratées à la dernière tentative sont reposées en premier, au plus
     * {@link #immediateRecalls(int)} (la moitié du passage, arrondie à l'inférieur) pour que la majorité des
     * questions reste DIFFÉRENTE (story #42) ; une ratée non reposée faute de place l'est au passage suivant (elle
     * reste « ratée lors de son dernier passage »). Puis les questions absentes de la dernière tentative : d'abord
     * celles ratées la dernière fois qu'elles ont été posées, puis celles jamais posées, puis les moins récemment
     * posées ; à priorité égale, au hasard. Les autres questions de la dernière tentative passent en dernier (elles
     * ne reviennent que si la banque ou le quota de leur type ne permet pas de les éviter, ratées d'abord). Une
     * tentative antérieure à la banque ({@code questionIds} {@code null}) ne compte que pour ses questions ratées.
     */
    static List<ExamDefinition.Question> draw(List<ExamDefinition.Question> bank, List<ExamAttempt> previous,
                                              int count, RandomGenerator random) {
        Set<String> lastAttempt = askedLastTime(previous);
        Map<String, Instant> lastAsked = new HashMap<>();
        previous.forEach(a -> asked(a).forEach(id ->
                lastAsked.merge(id, a.attemptedAt(), (x, y) -> x.isAfter(y) ? x : y)));
        Set<String> missedWhenLastAsked = missedBefore(previous);
        Set<String> missedLastTime = ExamHistory.missedLastTime(previous);
        List<ExamDefinition.Question> candidates = new ArrayList<>(bank);
        shuffle(candidates, random); // départage aléatoire, le tri suivant étant stable
        Set<String> recallNow = new HashSet<>();
        candidates.stream().filter(q -> missedLastTime.contains(q.id())).limit(immediateRecalls(count))
                .forEach(q -> recallNow.add(q.id()));
        candidates.sort(Comparator
                .comparing((ExamDefinition.Question q) -> recallNow.contains(q.id()) ? 0
                        : lastAttempt.contains(q.id()) ? 2 : 1)
                .thenComparing(q -> !missedWhenLastAsked.contains(q.id()))
                .thenComparing(q -> lastAsked.get(q.id()), Comparator.nullsFirst(Comparator.naturalOrder())));
        // Story #22 : chaque type de question de la banque (choix, réponse courte) figure dans le passage, à
        // proportion de sa part dans la banque (au moins 1, au plus ceil(count x part)) : la mieux classée de
        // chaque type d'abord, puis le reste dans l'ordre de priorité sans dépasser le quota du type. Ainsi deux
        // passages réussis parcourent toute la banque sans répétition (le quota ne peut retarder qu'une
        // question ratée au passage suivant).
        Map<ExamDefinition.QuestionType, Integer> inBank = new HashMap<>();
        bank.forEach(q -> inBank.merge(q.type(), 1, Integer::sum));
        Map<ExamDefinition.QuestionType, Integer> quota = new HashMap<>();
        inBank.forEach((type, n) -> quota.put(type, Math.max(1, (count * n + bank.size() - 1) / bank.size())));
        Map<ExamDefinition.QuestionType, Integer> taken = new HashMap<>();
        Set<ExamDefinition.Question> chosen = new LinkedHashSet<>();
        for (ExamDefinition.Question q : candidates) {
            if (chosen.size() < count && !taken.containsKey(q.type())) {
                chosen.add(q);
                taken.put(q.type(), 1);
            }
        }
        for (ExamDefinition.Question q : candidates) {
            if (chosen.size() < count && !chosen.contains(q) && taken.get(q.type()) < quota.get(q.type())) {
                chosen.add(q);
                taken.merge(q.type(), 1, Integer::sum);
            }
        }
        for (ExamDefinition.Question q : candidates) { // quotas arrondis trop bas : complément par priorité
            if (chosen.size() < count) {
                chosen.add(q);
            }
        }
        return candidates.stream().filter(chosen::contains).toList();
    }

    /** Nombre maximal de questions ratées à la dernière tentative reposées tout de suite (story #125). */
    static int immediateRecalls(int count) {
        return count / 2;
    }

    /** Questions posées par une tentative (ses seules ratées pour une tentative antérieure à la banque). */
    private static List<String> asked(ExamAttempt a) {
        return a.questionIds() != null ? a.questionIds()
                : a.missedQuestionIds() != null ? a.missedQuestionIds() : List.of();
    }

    /** Questions ratées la dernière fois qu'elles ont été posées (rappel actif ; présentées en premier). */
    static Set<String> missedBefore(List<ExamAttempt> previous) {
        Set<String> missed = new HashSet<>();
        previous.stream().sorted(Comparator.comparing(ExamAttempt::attemptedAt)).forEach(a -> {
            List<String> wrong = a.missedQuestionIds() != null ? a.missedQuestionIds() : List.of();
            for (String id : asked(a)) {
                if (wrong.contains(id)) {
                    missed.add(id);
                } else {
                    missed.remove(id);
                }
            }
        });
        return missed;
    }

    /** Questions posées à la dernière tentative (vide sans tentative ; story #42). */
    static Set<String> askedLastTime(List<ExamAttempt> previous) {
        return previous.stream().max(Comparator.comparing(ExamAttempt::attemptedAt))
                .map(a -> Set.copyOf(asked(a))).orElse(Set.of());
    }

    /**
     * Ordre de présentation (fonction pure pour un générateur donné) : questions ratées la dernière fois qu'elles
     * ont été posées d'abord, puis les autres, chaque groupe mélangé ; options mélangées. Les réponses étant envoyées par
     * identifiant, l'ordre n'a aucun effet sur la correction (aucune option ne doit donc dépendre de sa position,
     * comme « all of the above » : vérifié par {@code ExamQualityTest}).
     */
    static List<ExamResponse.QuestionView> presentationOrder(List<ExamDefinition.Question> questions,
                                                             Set<String> missedFirst, RandomGenerator random) { // missedFirst : ratées lors de leur dernier passage
        List<ExamDefinition.Question> missed = new ArrayList<>();
        List<ExamDefinition.Question> others = new ArrayList<>();
        questions.forEach(q -> (missedFirst.contains(q.id()) ? missed : others).add(q));
        shuffle(missed, random);
        shuffle(others, random);
        List<ExamResponse.QuestionView> views = new ArrayList<>();
        for (ExamDefinition.Question q : concat(missed, others)) {
            List<ExamDefinition.Option> options = new ArrayList<>(q.options());
            shuffle(options, random);
            views.add(ExamResponse.QuestionView.of(q, List.copyOf(options)));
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

    /** Réponse inutilisable (code renvoyé dans {@code errors}/{@code fieldCodes}) ou {@code null}. */
    private static ErrorCode answerProblem(ExamDefinition.Question q, String answer) {
        if (!q.isShortAnswer()) {
            return answer == null || q.options().stream().noneMatch(o -> o.id().equals(answer))
                    ? ErrorCode.EXAM_CHOOSE_OPTION : null;
        }
        if (answer == null || answer.isBlank()) {
            return ErrorCode.EXAM_SHORT_ANSWER_REQUIRED;
        }
        return answer.strip().length() > ExamDefinition.MAX_SHORT_ANSWER_LENGTH
                ? ErrorCode.EXAM_SHORT_ANSWER_TOO_LONG : null;
    }

    /**
     * Correction (fonction pure) de toutes les questions de l'examen (examen sans tirage).
     *
     * @throws InvalidExamAnswersException réponses manquantes, inconnues ou hors des options
     */
    static ExamResult grade(ExamDefinition exam, Map<String, String> answers) {
        return grade(exam, exam.questions().stream().map(ExamDefinition.Question::id).toList(), answers);
    }

    /**
     * Correction (fonction pure) des questions tirées {@code asked}. Chaque question tirée doit avoir une réponse
     * parmi ses options et aucune autre question n'est acceptée ; total = nombre de questions tirées.
     *
     * @throws StaleExamException une réponse porte sur une question de la banque qui n'a pas été tirée, ou une
     *                            question tirée n'existe plus (examen rechargé ailleurs ou modifié)
     * @throws InvalidExamAnswersException réponses manquantes, inconnues ou hors des options
     */
    static ExamResult grade(ExamDefinition exam, List<String> asked, Map<String, String> answers) {
        return grade(exam, asked, answers, Map.of());
    }

    /**
     * Correction (fonction pure) des questions tirées, chaque correction renvoyant vers la section du cours de sa
     * question ({@link ExamDefinition.Question#section()}) si {@code sectionTitles} (numéro -> titre des sections
     * du cours) la contient, sinon sans lien (story #39).
     */
    static ExamResult grade(ExamDefinition exam, List<String> asked, Map<String, String> answers,
                            Map<Integer, String> sectionTitles) {
        return grade(exam, asked, answers, sectionTitles, ExamResult.LinkConfirmations.NONE);
    }

    /**
     * Comme ci-dessus ; story #101 : chaque lien de révision indique s'il a été confirmé par un expert humain
     * ({@code confirmations}) ou s'il reste une proposition automatique.
     */
    static ExamResult grade(ExamDefinition exam, List<String> asked, Map<String, String> answers,
                            Map<Integer, String> sectionTitles, ExamResult.LinkConfirmations confirmations) {
        Map<String, String> given = answers == null ? Map.of() : answers;
        Map<String, ExamDefinition.Question> bank = new LinkedHashMap<>();
        exam.questions().forEach(q -> bank.put(q.id(), q));
        Set<String> drawn = new LinkedHashSet<>(asked);
        if (!bank.keySet().containsAll(drawn)
                || given.keySet().stream().anyMatch(id -> bank.containsKey(id) && !drawn.contains(id))) {
            throw new StaleExamException();
        }
        FieldErrors errors = new FieldErrors();
        List<ExamResult.Correction> corrections = new ArrayList<>();
        int correct = 0;
        for (String id : drawn) {
            ExamDefinition.Question q = bank.get(id);
            String answer = given.get(q.id());
            ErrorCode problem = answerProblem(q, answer);
            if (problem != null) {
                errors.put(q.id(), problem, problem == ErrorCode.EXAM_SHORT_ANSWER_TOO_LONG
                        ? Map.of("max", ExamDefinition.MAX_SHORT_ANSWER_LENGTH) : Map.of());
                continue;
            }
            boolean ok = q.accepts(answer);
            correct += ok ? 1 : 0;
            ExamResult.SectionLink section = q.section() != null && sectionTitles.containsKey(q.section())
                    ? new ExamResult.SectionLink(q.section(), sectionTitles.get(q.section()),
                            confirmations.confirmed(q, q.section(), sectionTitles.get(q.section()))) : null;
            corrections.add(new ExamResult.Correction(q.id(), q.isShortAnswer() ? answer.strip() : answer,
                    q.correctOptionId(), ok, q.servedExplanation(), q.isShortAnswer() ? q.servedExpectedAnswer() : null,
                    section));
        }
        for (String id : given.keySet()) {
            if (!bank.containsKey(id)) {
                errors.put(id, ErrorCode.UNKNOWN_QUESTION);
            }
        }
        if (!errors.isEmpty()) {
            throw new InvalidExamAnswersException(errors);
        }
        int total = drawn.size();
        boolean passed = passes(correct, total);
        return new ExamResult(exam.courseId(), correct, total, correct * 100 / total, PASS_THRESHOLD_PERCENT,
                passed, corrections, null);
    }

    /** Story #157 : journal des versions (facultatif : absent dans les tests unitaires). */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setRevisions(ExamQuestionRevisionRepository revisions) {
        this.revisions = revisions;
    }

    /** Story #63 : temps d'apprentissage (facultatif : absent dans les tests unitaires). */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setStudyTime(StudyTime studyTime) {
        this.studyTime = studyTime;
    }

    /** Durée créditée d'un examen (pur) : du tirage à la correction, entre 0 et {@link #MAX_EXAM_STUDY_TIME}. */
    public static Duration examDuration(Instant drawnAt, Instant correctedAt) {
        if (drawnAt == null || correctedAt == null || correctedAt.isBefore(drawnAt)) {
            return Duration.ZERO;
        }
        Duration d = Duration.between(drawnAt, correctedAt);
        return d.compareTo(MAX_EXAM_STUDY_TIME) > 0 ? MAX_EXAM_STUDY_TIME : d;
    }
}
