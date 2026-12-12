package com.learnai.reminder;

import com.learnai.activity.ActivityKind;
import com.learnai.activity.LearningActivity;
import com.learnai.activity.LearningStreak;
import com.learnai.dashboard.DashboardAction;
import com.learnai.dashboard.DashboardPlan;
import com.learnai.auth.PublicAddress;
import com.learnai.flashcard.FlashcardRoadmapState;
import com.learnai.mail.EmailKind;
import com.learnai.mail.EmailLinks;
import com.learnai.mail.MailQueue;
import com.learnai.mail.OutgoingEmail;
import com.learnai.roadmap.RoadmapNotFoundException;
import com.learnai.roadmap.RoadmapResponse;
import com.learnai.roadmap.RoadmapService;
import com.learnai.user.LearnerTimeZones;
import com.learnai.user.LearnerZone;
import com.learnai.user.User;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Story #32 : tâche planifiée de détection des cartes dues ({@code REVIEW_REMINDERS_INTERVAL}, PT10M par défaut).
 * Pour chaque compte vérifié aux rappels ACTIVÉS (index {@code ix_users_review_reminders}) : décision pure
 * {@link ReviewReminderPlan} dans le fuseau effectif de l'apprenant ; si un rappel est dû, réservation conditionnelle
 * du jour ({@link ReviewReminderPreferences#claim}, au plus un par jour même avec plusieurs instances) puis mise en
 * file d'un email {@link EmailKind#REVIEW_REMINDER} (langue du profil, lien {@code reviews?lang=}, expire au début
 * du jour suivant de l'apprenant : jamais envoyé le lendemain). Cartes dues = session du jour de TOUTES les
 * roadmaps (cours validés, cartes du glossaire comprises, plafond de nouvelles cartes appliqué), comme le tableau de
 * bord. « Déjà révisé » ({@link #REVIEW_KINDS}, story #146) = au moins une flashcard notée, une réponse au quiz de
 * révision, une réponse au quiz de fin de section ou un examen passé ce jour-là. Erreur sur un compte = WARN, les
 * autres continuent. {@code REVIEW_REMINDERS_ENABLED=false} désactive l'envoi sur l'instance. Tests : appeler
 * {@link #run()} directement (planification coupée).
 * <p>
 * Story #146 : ÉCHÉANCE PAR COMPTE : chaque décision enregistre {@code reviewReminderNextAt}
 * ({@link ReviewReminderPlan#nextCheck}) ; un passage ne lit que les comptes activés dont l'échéance est passée ou
 * absente (index {@code ix_users_review_reminders_next}) : un compte « trop tôt », déjà rappelé ou ayant déjà révisé
 * n'est plus relu avant son heure. Sans carte due : relu au plus tard après {@code REVIEW_REMINDERS_NOTHING_DUE_RECHECK}
 * (PT1H). Préférences, fuseau ou désinscription effacent l'échéance. Chaque rappel porte un lien de désinscription en
 * un clic signé ({@link UnsubscribeTokens}, {@link ReviewReminderUnsubscribeController}).
 */
@Component
public class ReviewReminders {

    private static final Logger LOG = LoggerFactory.getLogger(ReviewReminders.class);

    /**
     * Actions qui comptent comme « activité du jour déjà réalisée » : story #62, les mêmes que la série
     * ({@link LearningStreak#STREAK_KINDS} : révision ou section terminée).
     */
    public static final Set<ActivityKind> REVIEW_KINDS = LearningStreak.STREAK_KINDS;

    /** Délai de relecture par défaut d'un compte sans carte due (story #146). */
    public static final Duration DEFAULT_NOTHING_DUE_RECHECK = Duration.ofHours(1);

    private final MongoTemplate mongo;
    private final ReviewReminderPreferences preferences;
    private final LearnerTimeZones zones;
    private final LearningActivity activity;
    private final RoadmapService roadmaps;
    private final FlashcardRoadmapState flashcards;
    private final MailQueue mail;
    private final PublicAddress address;
    private final Clock clock;
    private final boolean enabled;
    private final UnsubscribeTokens unsubscribeTokens;
    private final Duration nothingDueRecheck;

    /** Sans lien de désinscription, relecture par défaut (tests). */
    public ReviewReminders(MongoTemplate mongo, ReviewReminderPreferences preferences, LearnerTimeZones zones,
                           LearningActivity activity, RoadmapService roadmaps, FlashcardRoadmapState flashcards,
                           MailQueue mail, PublicAddress address, Clock clock, boolean enabled) {
        this(mongo, preferences, zones, activity, roadmaps, flashcards, mail, address, clock, enabled, null,
                DEFAULT_NOTHING_DUE_RECHECK);
    }

    @Autowired
    public ReviewReminders(MongoTemplate mongo, ReviewReminderPreferences preferences, LearnerTimeZones zones,
                           LearningActivity activity, RoadmapService roadmaps, FlashcardRoadmapState flashcards,
                           MailQueue mail, PublicAddress address, Clock clock,
                           @Value("${app.reminders.enabled:true}") boolean enabled,
                           UnsubscribeTokens unsubscribeTokens,
                           @Value("${app.reminders.nothing-due-recheck:PT1H}") Duration nothingDueRecheck) {
        if (nothingDueRecheck.isNegative() || nothingDueRecheck.isZero()) {
            throw new IllegalStateException("REVIEW_REMINDERS_NOTHING_DUE_RECHECK must be positive.");
        }
        this.unsubscribeTokens = unsubscribeTokens;
        this.nothingDueRecheck = nothingDueRecheck;
        this.mongo = mongo;
        this.preferences = preferences;
        this.zones = zones;
        this.activity = activity;
        this.roadmaps = roadmaps;
        this.flashcards = flashcards;
        this.mail = mail;
        this.address = address;
        this.clock = clock;
        this.enabled = enabled;
    }

    /** Bilan d'un passage : nombre de comptes par décision, plus {@code FAILED} (erreur ou mise en file refusée). */
    public record Report(Map<ReviewReminderPlan.Outcome, Integer> outcomes, int failed) {

        public int sent() {
            return outcomes.getOrDefault(ReviewReminderPlan.Outcome.SEND, 0);
        }

        public int count(ReviewReminderPlan.Outcome outcome) {
            return outcomes.getOrDefault(outcome, 0);
        }
    }

    @Scheduled(initialDelayString = "${app.reminders.interval:PT10M}",
            fixedDelayString = "${app.reminders.interval:PT10M}")
    public void scheduled() {
        Report report = run();
        if (report.sent() > 0 || report.failed() > 0) {
            LOG.info("Review reminders: {} queued, {} failed ({}).", report.sent(), report.failed(),
                    report.outcomes());
        }
    }

    /** Un passage sur les comptes aux rappels activés dont l'échéance est passée ou absente. */
    public Report run() {
        Map<ReviewReminderPlan.Outcome, Integer> outcomes = new EnumMap<>(ReviewReminderPlan.Outcome.class);
        int failed = 0;
        if (!enabled) {
            return new Report(outcomes, 0);
        }
        Query query = Query.query(Criteria.where(ReviewReminderPreferences.ENABLED).is(true)
                .and("emailVerified").ne(false)
                .orOperator(Criteria.where(ReviewReminderPreferences.NEXT_AT).is(null),
                        Criteria.where(ReviewReminderPreferences.NEXT_AT).lte(clock.instant())));
        query.fields().include("email", "locale", "timeZone", "timeZoneSince", "pendingTimeZone",
                "pendingTimeZoneAt", ReviewReminderPreferences.ENABLED, ReviewReminderPreferences.HOUR,
                ReviewReminderPreferences.SENT_DAY, ReviewReminderPreferences.SENT_AT,
                ReviewReminderPreferences.NEXT_AT);
        List<String> roadmapIds = null;
        try (Stream<User> accounts = mongo.stream(query, User.class)) {
            for (User user : (Iterable<User>) accounts::iterator) {
                if (roadmapIds == null) {
                    roadmapIds = roadmaps.roadmaps().stream()
                            .sorted(java.util.Comparator.comparing(r -> !r.defaultRoadmap())) // défaut d'abord
                            .map(RoadmapService.RoadmapSummary::id).toList();
                }
                try {
                    ReviewReminderPlan.Outcome outcome = remind(user, roadmapIds);
                    if (outcome == null) {
                        failed++;
                    } else {
                        outcomes.merge(outcome, 1, Integer::sum);
                    }
                } catch (RuntimeException e) {
                    failed++;
                    LOG.warn("Review reminder of account {} skipped: {}", user.getId(), e.toString());
                }
            }
        }
        return new Report(outcomes, failed);
    }

    /** @return décision, ou {@code null} si le rappel dû n'a pas pu être mis en file */
    private ReviewReminderPlan.Outcome remind(User user, List<String> roadmapIds) {
        Instant now = clock.instant();
        LearnerZone zone = LearnerTimeZones.effective(LearnerTimeZones.stateOf(user), now, zones.defaultZone());
        String day = ReviewReminderPlan.day(now, zone.zone()).toString();
        int[] due = {0};
        DueState[] state = {null};
        ReviewReminderPlan.Preferences prefs = ReviewReminderPlan.Preferences.of(user.getReviewReminders(),
                user.getReviewReminderHour());
        ReviewReminderPlan.Outcome outcome = ReviewReminderPlan.decide(prefs,
                now, zone.zone(), user.getReviewReminderSentDay(), user.getReviewReminderSentAt(),
                () -> activity.didOn(user.getId(), ReviewReminderPlan.day(now, zone.zone()), REVIEW_KINDS),
                () -> {
                    state[0] = dueState(user.getId(), roadmapIds, zone);
                    return due[0] = state[0].count();
                },
                () -> state[0] != null && state[0].lesson() != null);
        if (outcome != ReviewReminderPlan.Outcome.SEND) {
            preferences.schedule(user, ReviewReminderPlan.nextCheck(outcome, prefs, now, zone.zone(),
                    user.getReviewReminderSentDay(), user.getReviewReminderSentAt(), nothingDueRecheck,
                    user.getPendingTimeZoneAt()));
            return outcome;
        }
        Instant next = ReviewReminderPlan.nextCheck(outcome, prefs, now, zone.zone(), day, now, nothingDueRecheck,
                user.getPendingTimeZoneAt());
        if (!preferences.claim(user.getId(), user.getReviewReminderSentDay(), user.getReviewReminderSentAt(), day,
                now, next)) {
            return ReviewReminderPlan.Outcome.ALREADY_SENT; // autre instance, ou préférences changées entre-temps
        }
        String base = address.current();
        String link = EmailLinks.reviews(base, null, user.getLocale());
        String unsubscribe = unsubscribeTokens == null ? null
                : EmailLinks.unsubscribe(base, unsubscribeTokens.issue(user.getId()), user.getLocale());
        String lesson = lessonLink(base, state[0] == null ? null : state[0].lesson(), user.getLocale());
        int streak = streakOf(user.getId(), now, zone);
        boolean queued = mail.enqueue(new OutgoingEmail(EmailKind.REVIEW_REMINDER, user.getEmail(), link,
                zone.nextDayStart(now), user.getLocale(), zone.zone().getId(), due[0], unsubscribe, lesson, streak));
        if (!queued) {
            preferences.release(user.getId(), day, now, user.getReviewReminderSentDay(),
                    user.getReviewReminderSentAt());
            return null;
        }
        return outcome;
    }

    /**
     * Story #62 : série en cours de l'apprenant (jours où il a révisé ou terminé une section, fuseau effectif) ;
     * jamais bloquant (erreur = 0, rappel sans série).
     */
    int streakOf(String userId, Instant now, LearnerZone zone) {
        try {
            return LearningStreak.at(activity.history(userId).days(), now, zone.zone()).current();
        } catch (RuntimeException e) {
            LOG.warn("Streak of account {} not read for its reminder: {}", userId, e.toString());
            return 0;
        }
    }

    /**
     * Story #147 : cartes dues et leçon lues ensemble. Story #62 : {@code lesson} = leçon à suivre de la PREMIÈRE
     * roadmap qui en a une (roadmap par défaut d'abord) : point de reprise, sinon premier cours commencé ou
     * disponible ({@link DashboardPlan#nextLesson}) ; null si rien à suivre.
     */
    record DueState(int count, DashboardAction lesson) {
    }

    /** Cartes dues aujourd'hui sur l'ensemble des roadmaps (cours validés dédoublonnés, une seule session). */
    int dueCount(String userId, List<String> roadmapIds, LearnerZone zone) {
        return dueState(userId, roadmapIds, zone).count();
    }

    DueState dueState(String userId, List<String> roadmapIds, LearnerZone zone) {
        Set<String> validated = new LinkedHashSet<>();
        DashboardAction lesson = null;
        for (String roadmapId : roadmapIds) {
            try {
                RoadmapResponse progress = roadmaps.progressOf(userId, roadmapId);
                validated.addAll(RoadmapService.validatedCourseIds(progress));
                if (lesson == null) {
                    lesson = lessonToFollow(progress);
                }
            } catch (RoadmapNotFoundException e) {
                // roadmap retirée entre-temps
            }
        }
        return new DueState(flashcards.session(userId, validated, zone).cards().size(), lesson);
    }

    /** Story #62 (pur) : leçon à suivre d'une roadmap (reprise ou cours à commencer), null sinon. */
    static DashboardAction lessonToFollow(RoadmapResponse roadmap) {
        DashboardAction next = DashboardPlan.nextLesson(roadmap);
        return next.courseId() == null ? null : next;
    }

    /**
     * Story #147 (pur) : lien du rappel vers la leçon en cours ({@link EmailLinks#course}, section de reprise,
     * langue du compte), null sans leçon en cours.
     */
    static String courseLink(String base, RoadmapResponse.Resume resume, String locale) {
        if (resume == null || resume.courseId() == null) {
            return null;
        }
        return EmailLinks.course(base, resume.courseId(), resume.section() > 0 ? resume.section() : null, locale);
    }

    /** Story #62 (pur) : lien vers la leçon à suivre (section de reprise si connue), null sans leçon. */
    static String lessonLink(String base, DashboardAction lesson, String locale) {
        if (lesson == null || lesson.courseId() == null) {
            return null;
        }
        Integer section = lesson.section() != null && lesson.section() > 0 ? lesson.section() : null;
        return EmailLinks.course(base, lesson.courseId(), section, locale);
    }
}
