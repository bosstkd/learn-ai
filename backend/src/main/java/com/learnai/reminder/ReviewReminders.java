package com.learnai.reminder;

import com.learnai.activity.ActivityKind;
import com.learnai.activity.LearningActivity;
import com.learnai.auth.PublicAddress;
import com.learnai.flashcard.FlashcardRoadmapState;
import com.learnai.mail.EmailKind;
import com.learnai.mail.EmailLinks;
import com.learnai.mail.MailQueue;
import com.learnai.mail.OutgoingEmail;
import com.learnai.roadmap.RoadmapNotFoundException;
import com.learnai.roadmap.RoadmapService;
import com.learnai.user.LearnerTimeZones;
import com.learnai.user.LearnerZone;
import com.learnai.user.User;
import java.time.Clock;
import java.time.Instant;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
 * bord. « Déjà révisé » = au moins une flashcard notée ou une réponse au quiz de révision ce jour-là
 * ({@link #REVIEW_KINDS}). Erreur sur un compte = WARN, les autres continuent. {@code REVIEW_REMINDERS_ENABLED=false}
 * désactive l'envoi sur l'instance. Tests : appeler {@link #run()} directement (planification coupée).
 */
@Component
public class ReviewReminders {

    private static final Logger LOG = LoggerFactory.getLogger(ReviewReminders.class);

    /** Actions qui comptent comme « déjà révisé aujourd'hui ». */
    public static final Set<ActivityKind> REVIEW_KINDS = Set.of(ActivityKind.FLASHCARD_REVIEW,
            ActivityKind.REVIEW_QUIZ_ANSWER);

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

    public ReviewReminders(MongoTemplate mongo, ReviewReminderPreferences preferences, LearnerTimeZones zones,
                           LearningActivity activity, RoadmapService roadmaps, FlashcardRoadmapState flashcards,
                           MailQueue mail, PublicAddress address, Clock clock,
                           @Value("${app.reminders.enabled:true}") boolean enabled) {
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

    /** Un passage sur tous les comptes aux rappels activés. */
    public Report run() {
        Map<ReviewReminderPlan.Outcome, Integer> outcomes = new EnumMap<>(ReviewReminderPlan.Outcome.class);
        int failed = 0;
        if (!enabled) {
            return new Report(outcomes, 0);
        }
        Query query = Query.query(Criteria.where(ReviewReminderPreferences.ENABLED).is(true)
                .and("emailVerified").ne(false));
        query.fields().include("email", "locale", "timeZone", "timeZoneSince", "pendingTimeZone",
                "pendingTimeZoneAt", ReviewReminderPreferences.ENABLED, ReviewReminderPreferences.HOUR,
                ReviewReminderPreferences.SENT_DAY, ReviewReminderPreferences.SENT_AT);
        List<String> roadmapIds = null;
        try (Stream<User> accounts = mongo.stream(query, User.class)) {
            for (User user : (Iterable<User>) accounts::iterator) {
                if (roadmapIds == null) {
                    roadmapIds = roadmaps.roadmaps().stream().map(RoadmapService.RoadmapSummary::id).toList();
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
        ReviewReminderPlan.Outcome outcome = ReviewReminderPlan.decide(
                ReviewReminderPlan.Preferences.of(user.getReviewReminders(), user.getReviewReminderHour()),
                now, zone.zone(), user.getReviewReminderSentDay(), user.getReviewReminderSentAt(),
                () -> activity.didOn(user.getId(), ReviewReminderPlan.day(now, zone.zone()), REVIEW_KINDS),
                () -> due[0] = dueCount(user.getId(), roadmapIds, zone));
        if (outcome != ReviewReminderPlan.Outcome.SEND) {
            return outcome;
        }
        if (!preferences.claim(user.getId(), user.getReviewReminderSentDay(), user.getReviewReminderSentAt(), day,
                now)) {
            return ReviewReminderPlan.Outcome.ALREADY_SENT; // autre instance, ou préférences changées entre-temps
        }
        String link = EmailLinks.reviews(address.current(), null, user.getLocale());
        boolean queued = mail.enqueue(new OutgoingEmail(EmailKind.REVIEW_REMINDER, user.getEmail(), link,
                zone.nextDayStart(now), user.getLocale(), zone.zone().getId(), due[0]));
        if (!queued) {
            preferences.release(user.getId(), day, now, user.getReviewReminderSentDay(),
                    user.getReviewReminderSentAt());
            return null;
        }
        return outcome;
    }

    /** Cartes dues aujourd'hui sur l'ensemble des roadmaps (cours validés dédoublonnés, une seule session). */
    int dueCount(String userId, List<String> roadmapIds, LearnerZone zone) {
        Set<String> validated = new LinkedHashSet<>();
        for (String roadmapId : roadmapIds) {
            try {
                validated.addAll(RoadmapService.validatedCourseIds(roadmaps.progressOf(userId, roadmapId)));
            } catch (RoadmapNotFoundException e) {
                // roadmap retirée entre-temps
            }
        }
        return flashcards.session(userId, validated, zone).cards().size();
    }
}
