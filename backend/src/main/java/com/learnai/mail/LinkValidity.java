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

    /** Une quantité d'une unité ({@code second|minute|hour|day}). */
    public record Part(long count, String unit) {
    }

    /** Décomposition (1 ou 2 parties) selon les règles ci-dessus. Pur. */
    public static java.util.List<Part> parts(Duration validity) {
        if (validity == null || validity.isNegative() || validity.isZero()) {
            throw new IllegalArgumentException("A link validity must be positive.");
        }
        long seconds = validity.toSeconds();
        if (seconds < 60) {
            return java.util.List.of(new Part(Math.max(1, seconds), "second"));
        }
        long minutes = validity.toMinutes();
        if (minutes < 60) {
            return java.util.List.of(new Part(minutes, "minute"));
        }
        long days = validity.toDays();
        if (days >= 2 && validity.equals(Duration.ofDays(days))) {
            return java.util.List.of(new Part(days, "day"));
        }
        long hours = validity.toHours();
        long rest = minutes - hours * 60;
        return rest == 0 ? java.util.List.of(new Part(hours, "hour"))
                : java.util.List.of(new Part(hours, "hour"), new Part(rest, "minute"));
    }

    /** En anglais (journaux, tests) ; les emails utilisent {@link EmailTemplates#validity}. */
    public static String describe(Duration validity) {
        return parts(validity).stream().map(p -> plural(p.count(), p.unit()))
                .collect(java.util.stream.Collectors.joining(" "));
    }

    private static String plural(long count, String unit) {
        return count + " " + unit + (count == 1 ? "" : "s");
    }
}
