package com.learnai.flashcard;

import java.time.Instant;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Story #125 : budget de temps par carte CALIBRÉ sur les séances réellement mesurées (fonction pure). Tant que
 * l'échantillon est trop petit ({@link #MIN_SESSIONS} séances prouvées de {@link #MIN_LEARNERS} apprenants), le
 * budget reste l'hypothèse {@link #DEFAULT_SECONDS_PER_CARD} (25 s : 20 cartes = 9 min) ; ensuite il vaut la
 * MÉDIANE des secondes par carte des séances (arrondie à la seconde supérieure). Une séance non prouvée
 * ({@code verifiedCards} 0) ou anormalement lente (plus de {@link #MAX_SECONDS_PER_CARD} s par carte : onglet
 * abandonné) est écartée. {@code targetSessions} / {@code targetSessionsWithinTarget} : séances d'au moins
 * {@link #TARGET_CARDS} cartes et celles d'entre elles terminées en moins de {@link #TARGET_MINUTES} minutes
 * (objectif de la story #40 vérifié sur de vrais apprenants).
 */
public final class ReviewTiming {

    public static final int DEFAULT_SECONDS_PER_CARD = 25;
    public static final int MIN_SESSIONS = 20;
    public static final int MIN_LEARNERS = 5;
    public static final int MAX_SECONDS_PER_CARD = 300;
    public static final int TARGET_CARDS = 20;
    public static final int TARGET_MINUTES = 10;

    private ReviewTiming() {
    }

    /**
     * Calibrage. {@code measured} : budget issu des mesures ; {@code medianSecondsPerCard} / {@code
     * p90SecondsPerCard} : null sans séance retenue ; {@code since} : début de la fenêtre observée.
     */
    public record Calibration(int secondsPerCard, boolean measured, int sessions, int learners, int cards,
                              Double medianSecondsPerCard, Double p90SecondsPerCard, int targetSessions,
                              int targetSessionsWithinTarget, int ignoredSessions, Instant since) {
    }

    public static Calibration of(List<ReviewSession> all, Instant since) {
        List<ReviewSession> kept = all.stream().filter(ReviewTiming::usable).toList();
        List<Double> perCard = kept.stream().map(ReviewSession::secondsPerCard).sorted(Comparator.naturalOrder())
                .toList();
        Set<String> learners = new HashSet<>();
        kept.forEach(s -> learners.add(s.userId()));
        int cards = kept.stream().mapToInt(ReviewSession::reviewedCards).sum();
        List<ReviewSession> target = kept.stream().filter(s -> s.reviewedCards() >= TARGET_CARDS).toList();
        int within = (int) target.stream().filter(s -> s.durationMs() < TARGET_MINUTES * 60_000L).count();
        Double median = perCard.isEmpty() ? null : percentile(perCard, 50);
        Double p90 = perCard.isEmpty() ? null : percentile(perCard, 90);
        boolean measured = kept.size() >= MIN_SESSIONS && learners.size() >= MIN_LEARNERS;
        int seconds = measured ? Math.max(1, (int) Math.ceil(median)) : DEFAULT_SECONDS_PER_CARD;
        return new Calibration(seconds, measured, kept.size(), learners.size(), cards, median, p90, target.size(),
                within, all.size() - kept.size(), since);
    }

    static boolean usable(ReviewSession s) {
        return s.reviewedCards() > 0 && s.verifiedCards() > 0 && s.durationMs() > 0
                && s.secondsPerCard() <= MAX_SECONDS_PER_CARD;
    }

    /** Centile (méthode du rang le plus proche) d'une liste triée non vide, arrondi au dixième. */
    static double percentile(List<Double> sorted, int percent) {
        int rank = Math.max(1, (int) Math.ceil(percent / 100.0 * sorted.size()));
        return Math.round(sorted.get(rank - 1) * 10) / 10.0;
    }
}
