package com.learnai.flashcard;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.EnumMap;
import java.util.Map;

/**
 * Algorithme SM-2 (SuperMemo 2, P. Woźniak), calcul pur. Pour une note de qualité q (voir {@link Rating}) :
 * <ul>
 *   <li>q &lt; 3 (AGAIN) : répétitions remises à 0, intervalle 1 jour ;</li>
 *   <li>q &ge; 3 : intervalle 1 jour à la 1re réussite, 6 jours à la 2e, puis intervalle précédent x facteur
 *   de facilité (arrondi), plafonné à {@link #MAX_INTERVAL_DAYS} ; répétitions + 1 ;</li>
 *   <li>dans tous les cas, facteur de facilité EF' = EF + (0,1 - (5 - q) x (0,08 + (5 - q) x 0,02)), au moins
 *   {@link #MIN_EASE_FACTOR} (AGAIN -0,54, HARD -0,14, GOOD inchangé, EASY +0,1).</li>
 * </ul>
 * Répétition le jour même (SM-2 d'origine, story #94) : une carte notée sous {@link #REPEAT_BELOW_QUALITY} (AGAIN,
 * HARD) revient à la fin de la séance du jour ({@link #repeatToday}) jusqu'à être notée GOOD ou EASY ; ces
 * répétitions ne modifient ni l'intervalle ni le facteur de facilité ({@link #previewRepeatIntervals}).
 */
public final class Sm2 {

    public static final double INITIAL_EASE_FACTOR = 2.5;
    public static final double MIN_EASE_FACTOR = 1.3;
    public static final int MAX_INTERVAL_DAYS = 3650;
    /** Note de qualité minimale pour qu'une carte ne soit pas répétée le jour même. */
    public static final int REPEAT_BELOW_QUALITY = 4;

    private Sm2() {
    }

    /** État SM-2 d'une carte ; {@link #NEW} = jamais révisée. */
    public record State(int repetitions, int intervalDays, double easeFactor) {

        public static final State NEW = new State(0, 0, INITIAL_EASE_FACTOR);
    }

    public static State next(State state, Rating rating) {
        int q = rating.quality();
        double ease = state.easeFactor() + (0.1 - (5 - q) * (0.08 + (5 - q) * 0.02));
        ease = Math.max(MIN_EASE_FACTOR, Math.round(ease * 100) / 100.0); // 2 décimales : pas de dérive flottante
        if (q < 3) {
            return new State(0, 1, ease);
        }
        int interval;
        if (state.repetitions() == 0) {
            interval = 1;
        } else if (state.repetitions() == 1) {
            interval = 6;
        } else {
            interval = (int) Math.min(MAX_INTERVAL_DAYS, Math.round(state.intervalDays() * state.easeFactor()));
        }
        return new State(state.repetitions() + 1, Math.max(1, interval), ease);
    }

    /** Intervalle (jours) que donnerait chaque note : affiché sous les boutons d'évaluation. */
    public static Map<Rating, Integer> previewIntervals(State state) {
        Map<Rating, Integer> preview = new EnumMap<>(Rating.class);
        for (Rating rating : Rating.values()) {
            preview.put(rating, next(state, rating).intervalDays());
        }
        return preview;
    }

    /** La carte doit-elle être répétée dans la séance du jour (note sous {@link #REPEAT_BELOW_QUALITY}) ? */
    public static boolean repeatToday(Rating rating) {
        return rating.quality() < REPEAT_BELOW_QUALITY;
    }

    /**
     * Intervalles affichés pour une répétition du jour même : 0 (encore aujourd'hui) pour AGAIN/HARD, intervalle
     * déjà programmé (inchangé) pour GOOD/EASY.
     */
    public static Map<Rating, Integer> previewRepeatIntervals(State state) {
        Map<Rating, Integer> preview = new EnumMap<>(Rating.class);
        for (Rating rating : Rating.values()) {
            preview.put(rating, repeatToday(rating) ? 0 : state.intervalDays());
        }
        return preview;
    }

    /** Fin du jour (minuit suivant, fuseau {@code zone}) de l'instant {@code at} : limite des répétitions du jour. */
    public static Instant endOfDay(Instant at, ZoneId zone) {
        return dueAt(at, 1, zone);
    }

    /**
     * Date d'échéance : minuit (fuseau {@code zone}) du jour de la révision + {@code intervalDays} jours. Une carte
     * révisée le soir est donc due dès le matin du jour prévu, et non à l'heure exacte de la révision.
     */
    public static Instant dueAt(Instant reviewedAt, int intervalDays, ZoneId zone) {
        LocalDate day = reviewedAt.atZone(zone).toLocalDate().plusDays(intervalDays);
        return day.atStartOfDay(zone).toInstant();
    }
}
