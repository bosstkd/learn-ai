package com.learnai.flashcard;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Story #125 : budget par carte calibré sur les séances mesurées. */
class ReviewTimingTest {

    private static final Instant T = Instant.parse("2026-12-01T00:00:00Z");

    private static ReviewSession session(String user, int cards, long seconds, int verified) {
        return new ReviewSession(null, user, null, cards, seconds * 1000, verified, T, T.plusSeconds(seconds));
    }

    @Test
    void withoutEnoughMeasuresTheBudgetStaysTheDefaultHypothesis() {
        ReviewTiming.Calibration none = ReviewTiming.of(List.of(), T);
        assertThat(none.secondsPerCard()).isEqualTo(ReviewTiming.DEFAULT_SECONDS_PER_CARD).isEqualTo(25);
        assertThat(none.measured()).isFalse();
        assertThat(none.medianSecondsPerCard()).isNull();
        // 19 séances : pas assez.
        List<ReviewSession> few = new ArrayList<>();
        for (int i = 0; i < ReviewTiming.MIN_SESSIONS - 1; i++) {
            few.add(session("u" + i, 20, 200, 20));
        }
        ReviewTiming.Calibration c = ReviewTiming.of(few, T);
        assertThat(c.measured()).isFalse();
        assertThat(c.secondsPerCard()).isEqualTo(25);
        assertThat(c.medianSecondsPerCard()).isEqualTo(10.0);
        // Assez de séances mais d'un seul apprenant : pas représentatif.
        List<ReviewSession> oneLearner = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            oneLearner.add(session("u", 20, 200, 20));
        }
        assertThat(ReviewTiming.of(oneLearner, T).measured()).isFalse();
    }

    @Test
    void enoughProvenSessionsGiveTheMedianAndTheShareOfTwentyCardSessionsUnderTenMinutes() {
        List<ReviewSession> sessions = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            sessions.add(session("u" + (i % 5), 20, 20 * 12, 20)); // 12 s/carte, 4 min
        }
        for (int i = 0; i < 10; i++) {
            sessions.add(session("u" + (i % 5), 20, 20 * 31, 20)); // 31 s/carte, 10 min 20 s
        }
        sessions.add(session("u1", 10, 10 * 18, 10)); // 18 s/carte (médiane)
        sessions.add(session("u2", 5, 5 * 400, 5)); // onglet abandonné : écartée
        sessions.add(session("u3", 5, 50, 0)); // non prouvée : écartée
        ReviewTiming.Calibration c = ReviewTiming.of(sessions, T);
        assertThat(c.measured()).isTrue();
        assertThat(c.sessions()).isEqualTo(21);
        assertThat(c.ignoredSessions()).isEqualTo(2);
        assertThat(c.learners()).isEqualTo(5);
        assertThat(c.cards()).isEqualTo(410);
        assertThat(c.medianSecondsPerCard()).isEqualTo(18.0);
        assertThat(c.secondsPerCard()).isEqualTo(18);
        assertThat(c.p90SecondsPerCard()).isEqualTo(31.0);
        assertThat(c.targetSessions()).isEqualTo(20);
        assertThat(c.targetSessionsWithinTarget()).isEqualTo(10);
        assertThat(c.since()).isEqualTo(T);
    }

    @Test
    void aFractionalMedianIsRoundedUp() {
        List<ReviewSession> sessions = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            sessions.add(session("u" + (i % 5), 4, 41, 4)); // 10,25 s/carte
        }
        assertThat(ReviewTiming.of(sessions, T).secondsPerCard()).isEqualTo(11);
        assertThat(ReviewTiming.of(sessions, T).medianSecondsPerCard()).isEqualTo(10.3);
    }

    /** Story #126 : seuils configurables (plus des valeurs figées) et validés. */
    @Test
    void thresholdsAreConfigurableAndValidated() {
        List<ReviewSession> sessions = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            sessions.add(session("u" + (i % 2), 10, 10 * 12, 10));
        }
        sessions.add(session("u1", 10, 10 * 200, 10)); // 200 s/carte
        assertThat(ReviewTiming.of(sessions, T).measured()).isFalse();
        ReviewTiming.Thresholds small = new ReviewTiming.Thresholds(6, 2, 100);
        ReviewTiming.Calibration c = ReviewTiming.of(sessions, T, small);
        assertThat(c.measured()).isTrue();
        assertThat(c.secondsPerCard()).isEqualTo(12);
        assertThat(c.ignoredSessions()).isEqualTo(1); // au-delà de 100 s/carte
        assertThat(c.thresholds()).isEqualTo(small);
        assertThat(ReviewTiming.of(sessions, T).thresholds()).isEqualTo(ReviewTiming.Thresholds.DEFAULT);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> new ReviewTiming.Thresholds(0, 5, 300))
                .isInstanceOf(IllegalArgumentException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> new ReviewTiming.Thresholds(20, 5, 0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    /** Story #126 : plafond suggéré par les données = barrière haute de Tukey (Q3 + 3 x IQR) des séances prouvées. */
    @Test
    void theDataSuggestAnOutlierCeiling() {
        List<ReviewSession> sessions = new ArrayList<>();
        for (int i = 1; i <= 20; i++) {
            sessions.add(session("u" + (i % 5), 1, i, 1)); // 1 à 20 s/carte
        }
        sessions.add(session("u1", 1, 900, 1)); // très lente : comptée dans la suggestion
        sessions.add(session("u2", 1, 5, 0)); // non prouvée : ignorée
        // 21 séances prouvées : Q1 = 6 (rang 6), Q3 = 16 (rang 16) => 16 + 3 x 10 = 46.
        assertThat(ReviewTiming.suggestedMaxSecondsPerCard(sessions, ReviewTiming.Thresholds.DEFAULT)).isEqualTo(46.0);
        assertThat(ReviewTiming.of(sessions, T).suggestedMaxSecondsPerCard()).isEqualTo(46.0);
        assertThat(ReviewTiming.suggestedMaxSecondsPerCard(sessions.subList(0, 10), ReviewTiming.Thresholds.DEFAULT))
                .isNull();
    }

    @Test
    void theServerMeasuredDurationRunsFromTheStartToTheLastRating() {
        assertThat(new ReviewSessionStart("s", "u", null, T, 0, null, T.plusSeconds(60)).measuredDurationMs())
                .isZero();
        assertThat(new ReviewSessionStart("s", "u", null, T, 3, T.plusSeconds(42), T.plusSeconds(60))
                .measuredDurationMs()).isEqualTo(42_000);
    }
}
