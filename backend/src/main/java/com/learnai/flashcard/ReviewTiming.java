package com.learnai.flashcard;

import java.time.Instant;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Story #125 : budget de temps par carte CALIBRÉ sur les séances réellement mesurées (fonction pure). Tant que
 * l'échantillon est trop petit ({@link Thresholds#minSessions} séances prouvées de {@link Thresholds#minLearners}
 * apprenants), le budget reste l'hypothèse {@link #DEFAULT_SECONDS_PER_CARD} (25 s : 20 cartes = 9 min) ; ensuite il
 * vaut la MÉDIANE des secondes par carte des séances (arrondie à la seconde supérieure). Une séance non prouvée
 * ({@code verifiedCards} 0) ou anormalement lente (plus de {@link Thresholds#maxSecondsPerCard} s par carte : onglet
 * abandonné) est écartée. {@code targetSessions} / {@code targetSessionsWithinTarget} : séances d'au moins
 * {@link #TARGET_CARDS} cartes et celles d'entre elles terminées en moins de {@link #TARGET_MINUTES} minutes.
 *
 * <p>Story #126 : les seuils sont CONFIGURABLES ({@code REVIEW_TIMING_MIN_SESSIONS}, {@code _MIN_LEARNERS},
 * {@code _MAX_SECONDS_PER_CARD} ; défauts {@link Thresholds#DEFAULT}) et exposés à l'administration avec un plafond
 * SUGGÉRÉ par les données ({@link #suggestedMaxSecondsPerCard} : barrière haute de Tukey Q3 + 3 x IQR des séances
 * prouvées) pour les revoir sur de vraies mesures.
 */
public final class ReviewTiming {

    public static final int DEFAULT_SECONDS_PER_CARD = 25;
    public static final int MIN_SESSIONS = 20;
    public static final int MIN_LEARNERS = 5;
    public static final int MAX_SECONDS_PER_CARD = 300;
    public static final int TARGET_CARDS = 20;
    public static final int TARGET_MINUTES = 10;
    /** Multiplicateur de l'écart interquartile de la barrière haute (Tukey « extrême »). */
    static final double OUTLIER_IQR_FACTOR = 3.0;

    private ReviewTiming() {
    }

    /** Seuils du calibrage (tous >= 1, sinon démarrage refusé). */
    public record Thresholds(int minSessions, int minLearners, int maxSecondsPerCard) {

        public static final Thresholds DEFAULT = new Thresholds(MIN_SESSIONS, MIN_LEARNERS, MAX_SECONDS_PER_CARD);

        public Thresholds {
            if (minSessions < 1 || minLearners < 1 || maxSecondsPerCard < 1) {
                throw new IllegalArgumentException("Review timing thresholds must be >= 1 (minSessions=" + minSessions
                        + ", minLearners=" + minLearners + ", maxSecondsPerCard=" + maxSecondsPerCard + ")");
            }
        }
    }

    /**
     * Calibrage. {@code measured} : budget issu des mesures ; {@code medianSecondsPerCard} / {@code
     * p90SecondsPerCard} : null sans séance retenue ; {@code since} : début de la fenêtre observée ;
     * {@code thresholds} : seuils appliqués ; {@code suggestedMaxSecondsPerCard} : plafond suggéré par les données
     * (null tant que moins de {@code minSessions} séances prouvées).
     */
    public record Calibration(int secondsPerCard, boolean measured, int sessions, int learners, int cards,
                              Double medianSecondsPerCard, Double p90SecondsPerCard, int targetSessions,
                              int targetSessionsWithinTarget, int ignoredSessions, Instant since,
                              Thresholds thresholds, Double suggestedMaxSecondsPerCard,
                              Thresholds configuredThresholds, ThresholdsReview thresholdsReview) {

        /** Constructeur sans révision (story #126) : seuils de la configuration, jamais revus en ligne. */
        public Calibration(int secondsPerCard, boolean measured, int sessions, int learners, int cards,
                           Double medianSecondsPerCard, Double p90SecondsPerCard, int targetSessions,
                           int targetSessionsWithinTarget, int ignoredSessions, Instant since,
                           Thresholds thresholds, Double suggestedMaxSecondsPerCard) {
            this(secondsPerCard, measured, sessions, learners, cards, medianSecondsPerCard, p90SecondsPerCard,
                    targetSessions, targetSessionsWithinTarget, ignoredSessions, since, thresholds,
                    suggestedMaxSecondsPerCard, thresholds, null);
        }

        /** Story #138 : même calibrage, avec les seuils de la configuration et la révision en ligne appliquée. */
        public Calibration withReview(Thresholds configured, ThresholdsReview review) {
            return new Calibration(secondsPerCard, measured, sessions, learners, cards, medianSecondsPerCard,
                    p90SecondsPerCard, targetSessions, targetSessionsWithinTarget, ignoredSessions, since, thresholds,
                    suggestedMaxSecondsPerCard, configured, review);
        }
    }

    /**
     * Story #138 : révision des seuils par un administrateur ({@code PUT /api/admin/review-timing/thresholds}) :
     * qui, quand, et ce que les mesures montraient alors (séances retenues, apprenants, plafond suggéré) pour juger
     * si elle doit être refaite. null dans {@link Calibration} = seuils de la configuration, jamais revus.
     */
    public record ThresholdsReview(String reviewedBy, Instant reviewedAt, int sessionsAtReview, int learnersAtReview,
                                   Double suggestedMaxAtReview) {
    }

    public static Calibration of(List<ReviewSession> all, Instant since) {
        return of(all, since, Thresholds.DEFAULT);
    }

    public static Calibration of(List<ReviewSession> all, Instant since, Thresholds thresholds) {
        List<ReviewSession> kept = all.stream().filter(s -> usable(s, thresholds)).toList();
        List<Double> perCard = kept.stream().map(ReviewSession::secondsPerCard).sorted(Comparator.naturalOrder())
                .toList();
        Set<String> learners = new HashSet<>();
        kept.forEach(s -> learners.add(s.userId()));
        int cards = kept.stream().mapToInt(ReviewSession::reviewedCards).sum();
        List<ReviewSession> target = kept.stream().filter(s -> s.reviewedCards() >= TARGET_CARDS).toList();
        int within = (int) target.stream().filter(s -> s.durationMs() < TARGET_MINUTES * 60_000L).count();
        Double median = perCard.isEmpty() ? null : percentile(perCard, 50);
        Double p90 = perCard.isEmpty() ? null : percentile(perCard, 90);
        boolean measured = kept.size() >= thresholds.minSessions() && learners.size() >= thresholds.minLearners();
        int seconds = measured ? Math.max(1, (int) Math.ceil(median)) : DEFAULT_SECONDS_PER_CARD;
        return new Calibration(seconds, measured, kept.size(), learners.size(), cards, median, p90, target.size(),
                within, all.size() - kept.size(), since, thresholds, suggestedMaxSecondsPerCard(all, thresholds));
    }

    /**
     * Plafond par carte suggéré par les données (pur) : barrière haute Q3 + 3 x IQR des secondes par carte de TOUTES
     * les séances prouvées (y compris celles au-delà du plafond actuel), arrondie au dixième ; null s'il y en a moins
     * que {@code minSessions}.
     */
    static Double suggestedMaxSecondsPerCard(List<ReviewSession> all, Thresholds thresholds) {
        List<Double> proven = all.stream().filter(ReviewTiming::proven).map(ReviewSession::secondsPerCard)
                .sorted(Comparator.naturalOrder()).toList();
        if (proven.size() < thresholds.minSessions()) {
            return null;
        }
        double q1 = percentile(proven, 25);
        double q3 = percentile(proven, 75);
        return Math.round((q3 + OUTLIER_IQR_FACTOR * (q3 - q1)) * 10) / 10.0;
    }

    static boolean usable(ReviewSession s) {
        return usable(s, Thresholds.DEFAULT);
    }

    static boolean usable(ReviewSession s, Thresholds thresholds) {
        return proven(s) && s.secondsPerCard() <= thresholds.maxSecondsPerCard();
    }

    private static boolean proven(ReviewSession s) {
        return s.reviewedCards() > 0 && s.verifiedCards() > 0 && s.durationMs() > 0;
    }

    /** Centile (méthode du rang le plus proche) d'une liste triée non vide, arrondi au dixième. */
    static double percentile(List<Double> sorted, int percent) {
        int rank = Math.max(1, (int) Math.ceil(percent / 100.0 * sorted.size()));
        return Math.round(sorted.get(rank - 1) * 10) / 10.0;
    }
}
