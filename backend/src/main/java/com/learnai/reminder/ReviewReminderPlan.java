package com.learnai.reminder;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;

/**
 * Story #32 : décision PURE d'envoyer (ou non) le rappel de révision d'un apprenant à l'instant {@code now}, dans
 * SON fuseau. Ordre des contrôles (les moins coûteux d'abord ; lectures en base seulement si nécessaire, via les
 * fournisseurs) : rappels désactivés, heure choisie pas encore atteinte, rappel déjà envoyé ce jour (ou depuis moins
 * de {@link #MIN_INTERVAL}, cas d'un changement de fuseau), déjà révisé ce jour, aucune carte due.
 */
public final class ReviewReminderPlan {

    /** Heure par défaut (heure locale) quand l'apprenant n'en a pas choisi. */
    public static final int DEFAULT_HOUR = 18;
    /** Intervalle minimal entre deux rappels, quel que soit le fuseau (un changement de fuseau ne double rien). */
    public static final Duration MIN_INTERVAL = Duration.ofHours(12);

    /** Résultat de la décision. */
    public enum Outcome {
        DISABLED, TOO_EARLY, ALREADY_SENT, ALREADY_REVIEWED, NOTHING_DUE, SEND
    }

    /** Préférences enregistrées (valeurs stockées, {@code null} = défauts : désactivé, 18 h). */
    public record Preferences(boolean enabled, int hour) {

        public Preferences {
            if (hour < 0 || hour > 23) {
                throw new IllegalArgumentException("hour must be between 0 and 23");
            }
        }

        public static Preferences of(Boolean enabled, Integer hour) {
            return new Preferences(Boolean.TRUE.equals(enabled),
                    hour == null || hour < 0 || hour > 23 ? DEFAULT_HOUR : hour);
        }
    }

    private ReviewReminderPlan() {
    }

    /** Jour civil de l'apprenant (clé « une fois par jour »). */
    public static LocalDate day(Instant now, ZoneId zone) {
        return LocalDate.ofInstant(now, zone);
    }

    /**
     * @param sentDay       jour du dernier rappel ({@code AAAA-MM-JJ}, null = jamais)
     * @param sentAt        instant du dernier rappel (null = jamais)
     * @param reviewedToday lu seulement si les contrôles précédents passent
     * @param dueCount      lu seulement en dernier
     */
    public static Outcome decide(Preferences preferences, Instant now, ZoneId zone, String sentDay, Instant sentAt,
                                 BooleanSupplier reviewedToday, IntSupplier dueCount) {
        if (!preferences.enabled()) {
            return Outcome.DISABLED;
        }
        ZonedDateTime local = now.atZone(zone);
        if (local.getHour() < preferences.hour()) {
            return Outcome.TOO_EARLY;
        }
        if (day(now, zone).toString().equals(sentDay)
                || sentAt != null && sentAt.plus(MIN_INTERVAL).isAfter(now)) {
            return Outcome.ALREADY_SENT;
        }
        if (reviewedToday.getAsBoolean()) {
            return Outcome.ALREADY_REVIEWED;
        }
        return dueCount.getAsInt() > 0 ? Outcome.SEND : Outcome.NOTHING_DUE;
    }
}
