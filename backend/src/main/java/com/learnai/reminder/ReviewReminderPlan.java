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
 * <p>
 * Story #62 : rappel QUOTIDIEN de la série : « activité du jour déjà réalisée » ({@code ALREADY_REVIEWED}) =
 * révision OU section terminée ce jour ({@code LearningStreak.STREAK_KINDS}) ; sans carte due, le rappel part quand
 * même s'il y a une leçon à suivre ({@link #decide(Preferences, Instant, ZoneId, String, Instant, BooleanSupplier,
 * IntSupplier, BooleanSupplier)}) ; {@code NOTHING_DUE} = rien à proposer (ni carte, ni leçon).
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
        return decide(preferences, now, zone, sentDay, sentAt, reviewedToday, dueCount, () -> false);
    }

    /**
     * Story #62 : comme ci-dessus ; sans carte due, {@code SEND} si {@code lessonToFollow} (lu en tout dernier,
     * après {@code dueCount}), sinon {@code NOTHING_DUE}.
     */
    public static Outcome decide(Preferences preferences, Instant now, ZoneId zone, String sentDay, Instant sentAt,
                                 BooleanSupplier reviewedToday, IntSupplier dueCount,
                                 BooleanSupplier lessonToFollow) {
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
        return dueCount.getAsInt() > 0 || lessonToFollow.getAsBoolean() ? Outcome.SEND : Outcome.NOTHING_DUE;
    }

    /**
     * Story #146 : PROCHAINE ÉCHÉANCE du compte ({@code users.reviewReminderNextAt}, indexée) : instant avant lequel
     * un nouveau passage rendrait forcément la même décision (aucun envoi) ; la tâche ne relit le compte qu'à partir
     * de là. Pure.
     * <ul>
     *   <li>{@code TOO_EARLY} : aujourd'hui à l'heure choisie ;</li>
     *   <li>{@code SEND} (avec {@code sentDay} = aujourd'hui, {@code sentAt} = now), {@code ALREADY_SENT},
     *   {@code ALREADY_REVIEWED} : demain à l'heure choisie (ou dès maintenant si le jour n'est pas celui du dernier
     *   envoi), jamais avant {@code sentAt + MIN_INTERVAL} ;</li>
     *   <li>{@code NOTHING_DUE} : demain à l'heure choisie, au plus tard dans {@code nothingDueRecheck} (un cours
     *   validé ou une carte ajoutée dans la journée rend des cartes dues) ;</li>
     *   <li>{@code DISABLED} : null (le compte sort de la requête).</li>
     * </ul>
     *
     * @param zoneChangeAt entrée en vigueur d'un fuseau en attente (null sinon) : l'échéance ne la dépasse jamais,
     *                     l'heure locale change avec le fuseau
     */
    public static Instant nextCheck(Outcome outcome, Preferences preferences, Instant now, ZoneId zone,
                                    String sentDay, Instant sentAt, Duration nothingDueRecheck,
                                    Instant zoneChangeAt) {
        if (outcome == Outcome.DISABLED) {
            return null;
        }
        LocalDate today = day(now, zone);
        Instant todayAtHour = today.atTime(preferences.hour(), 0).atZone(zone).toInstant();
        Instant tomorrowAtHour = today.plusDays(1).atTime(preferences.hour(), 0).atZone(zone).toInstant();
        Instant next = switch (outcome) {
            case TOO_EARLY -> todayAtHour;
            case NOTHING_DUE -> earliest(tomorrowAtHour, now.plus(nothingDueRecheck));
            case ALREADY_REVIEWED -> latest(tomorrowAtHour, intervalEnd(sentAt));
            case ALREADY_SENT, SEND -> latest(today.toString().equals(sentDay) ? tomorrowAtHour : now,
                    intervalEnd(sentAt));
            default -> throw new IllegalStateException(outcome.name());
        };
        if (zoneChangeAt != null && zoneChangeAt.isAfter(now)) {
            next = earliest(next, zoneChangeAt);
        }
        return latest(next, now);
    }

    private static Instant intervalEnd(Instant sentAt) {
        return sentAt == null ? null : sentAt.plus(MIN_INTERVAL);
    }

    private static Instant latest(Instant a, Instant b) {
        return b == null || a.isAfter(b) ? a : b;
    }

    private static Instant earliest(Instant a, Instant b) {
        return a.isBefore(b) ? a : b;
    }
}
