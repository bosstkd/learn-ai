package com.learnai.mail;

import java.time.Duration;

/**
 * Durée de validité d'un lien, écrite en anglais dans les emails (pur, testable) : les textes suivent la
 * configuration ({@code EMAIL_VERIFICATION_TTL}, {@code PASSWORD_RESET_TTL}) au lieu d'une durée figée.
 * <ul>
 *   <li>moins d'une minute : en secondes ;</li>
 *   <li>moins d'une heure : en minutes (arrondi inférieur) ;</li>
 *   <li>au moins 2 jours et multiple d'un jour : en jours ;</li>
 *   <li>sinon : en heures, minutes restantes comprises (« 1 hour 30 minutes », « 24 hours »).</li>
 * </ul>
 */
public final class LinkValidity {

    private LinkValidity() {
    }

    public static String describe(Duration validity) {
        if (validity == null || validity.isNegative() || validity.isZero()) {
            throw new IllegalArgumentException("A link validity must be positive.");
        }
        long seconds = validity.toSeconds();
        if (seconds < 60) {
            return plural(Math.max(1, seconds), "second");
        }
        long minutes = validity.toMinutes();
        if (minutes < 60) {
            return plural(minutes, "minute");
        }
        long days = validity.toDays();
        if (days >= 2 && validity.equals(Duration.ofDays(days))) {
            return plural(days, "day");
        }
        long hours = validity.toHours();
        long rest = minutes - hours * 60;
        return rest == 0 ? plural(hours, "hour") : plural(hours, "hour") + " " + plural(rest, "minute");
    }

    private static String plural(long count, String unit) {
        return count + " " + unit + (count == 1 ? "" : "s");
    }
}
