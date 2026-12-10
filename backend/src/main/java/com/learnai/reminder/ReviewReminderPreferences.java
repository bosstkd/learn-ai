package com.learnai.reminder;

import com.learnai.user.LearnerTimeZones;
import com.learnai.user.User;
import java.time.Instant;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

/**
 * Story #32 : préférences de rappel stockées sur le compte ({@code users.reviewReminders},
 * {@code reviewReminderHour}) et trace du dernier envoi ({@code reviewReminderSentDay}/{@code SentAt}). Écritures
 * CIBLÉES ({@code $set}) : jamais de réécriture du document entier.
 */
@Component
public class ReviewReminderPreferences {

    static final String ENABLED = "reviewReminders";
    static final String HOUR = "reviewReminderHour";
    static final String SENT_DAY = "reviewReminderSentDay";
    static final String SENT_AT = "reviewReminderSentAt";
    static final String NEXT_AT = User.REVIEW_REMINDER_NEXT_AT;

    private final MongoTemplate mongo;
    private final LearnerTimeZones zones;

    public ReviewReminderPreferences(MongoTemplate mongo, LearnerTimeZones zones) {
        this.mongo = mongo;
        this.zones = zones;
    }

    /** Préférences du compte, {@code null} si le compte n'existe plus (1 lecture). */
    public ReviewReminderSettings get(String userId) {
        User user = mongo.findOne(Query.query(Criteria.where("_id").is(userId)), User.class);
        return user == null ? null : settingsOf(user, zones.zoneOfAccount(user).getId());
    }

    static ReviewReminderSettings settingsOf(User user, String zone) {
        ReviewReminderPlan.Preferences p = ReviewReminderPlan.Preferences.of(user.getReviewReminders(),
                user.getReviewReminderHour());
        return new ReviewReminderSettings(p.enabled(), p.hour(), zone, user.getReviewReminderSentDay());
    }

    /** Enregistre les préférences ; {@code false} si le compte n'existe plus. */
    public boolean update(String userId, boolean enabled, int hour) {
        ReviewReminderPlan.Preferences checked = new ReviewReminderPlan.Preferences(enabled, hour);
        return mongo.updateFirst(Query.query(Criteria.where("_id").is(userId)),
                new Update().set(ENABLED, checked.enabled()).set(HOUR, checked.hour()).unset(NEXT_AT), User.class)
                .getMatchedCount() > 0;
    }

    /**
     * Story #146 : désinscription en un clic (lien signé de l'email) : rappels désactivés, heure gardée.
     * Idempotent ; {@code false} si le compte n'existe plus.
     */
    public boolean unsubscribe(String userId) {
        return mongo.updateFirst(Query.query(Criteria.where("_id").is(userId)),
                new Update().set(ENABLED, false).unset(NEXT_AT), User.class).getMatchedCount() > 0;
    }

    /**
     * Story #146 : enregistre la prochaine échéance du compte, CONDITIONNÉE par ce qui a servi à la calculer
     * (rappels activés, heure, trace d'envoi, fuseau) : une modification concurrente (qui efface l'échéance) n'est
     * jamais recouverte par une échéance périmée.
     */
    public void schedule(User read, Instant nextAt) {
        Criteria unchanged = Criteria.where("_id").is(read.getId()).and(ENABLED).is(true)
                .and(HOUR).is(read.getReviewReminderHour())
                .and(SENT_DAY).is(read.getReviewReminderSentDay()).and(SENT_AT).is(read.getReviewReminderSentAt())
                .and("timeZone").is(read.getTimeZone()).and("pendingTimeZone").is(read.getPendingTimeZone());
        Update update = nextAt == null ? new Update().unset(NEXT_AT) : new Update().set(NEXT_AT, nextAt);
        mongo.updateFirst(Query.query(unchanged), update, User.class);
    }

    /**
     * Réserve l'envoi du jour : écriture CONDITIONNÉE par la trace lue ({@code previousDay}/{@code previousAt})
     * et par des rappels toujours activés => deux instances (ou deux passages) n'envoient jamais deux rappels.
     *
     * @return {@code true} si la réservation est acquise
     */
    public boolean claim(String userId, String previousDay, Instant previousAt, String day, Instant now) {
        return claim(userId, previousDay, previousAt, day, now, null);
    }

    /** Story #146 : réservation + prochaine échéance (null = aucune) dans la même écriture. */
    public boolean claim(String userId, String previousDay, Instant previousAt, String day, Instant now,
                         Instant nextAt) {
        Query unchanged = Query.query(Criteria.where("_id").is(userId).and(ENABLED).is(true)
                .and(SENT_DAY).is(previousDay).and(SENT_AT).is(previousAt));
        Update update = new Update().set(SENT_DAY, day).set(SENT_AT, now);
        if (nextAt == null) {
            update.unset(NEXT_AT);
        } else {
            update.set(NEXT_AT, nextAt);
        }
        return mongo.updateFirst(unchanged, update, User.class).getModifiedCount() > 0;
    }

    /** Annule une réservation dont l'email n'a pas pu être mis en file (trace précédente rétablie). */
    public void release(String userId, String day, Instant at, String previousDay, Instant previousAt) {
        Update back = new Update();
        if (previousDay == null) {
            back.unset(SENT_DAY);
        } else {
            back.set(SENT_DAY, previousDay);
        }
        if (previousAt == null) {
            back.unset(SENT_AT);
        } else {
            back.set(SENT_AT, previousAt);
        }
        back.unset(NEXT_AT); // nouvel essai au prochain passage
        mongo.updateFirst(Query.query(Criteria.where("_id").is(userId).and(SENT_DAY).is(day).and(SENT_AT).is(at)),
                back, User.class);
    }
}
