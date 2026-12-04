package com.learnai.user;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

/**
 * Fuseau EFFECTIF d'un apprenant (story #99) : {@code zone} définit son « jour » ; {@code since} = instant où ce
 * fuseau est entré en vigueur après un changement ({@code null} = depuis toujours). Le jour en cours commence au
 * plus tard de minuit (dans {@code zone}) et de {@code since} : un changement de fuseau ne fait jamais commencer un
 * jour plus tôt, il ne peut donc pas « avancer » le plafond de nouvelles cartes.
 */
public record LearnerZone(ZoneId zone, Instant since) {

    public static LearnerZone of(ZoneId zone) {
        return new LearnerZone(zone, null);
    }

    /** Date du jour (calendrier de {@code zone}). */
    public LocalDate date(Instant now) {
        return LocalDate.ofInstant(now, zone);
    }

    /** Début du jour en cours : minuit de {@code zone}, ou l'entrée en vigueur du fuseau si elle est plus récente. */
    public Instant dayStart(Instant now) {
        Instant midnight = date(now).atStartOfDay(zone).toInstant();
        return since != null && since.isAfter(midnight) && !since.isAfter(now) ? since : midnight;
    }

    /** Début du jour suivant (minuit suivant dans {@code zone}). */
    public Instant nextDayStart(Instant now) {
        return date(now).plusDays(1).atStartOfDay(zone).toInstant();
    }

    /** Identifiant du jour en cours, unique pour un apprenant : date + fuseau (ex. {@code 2026-12-04@Europe/Paris}). */
    public String dayKey(Instant now) {
        return date(now) + "@" + zone.getId();
    }
}
