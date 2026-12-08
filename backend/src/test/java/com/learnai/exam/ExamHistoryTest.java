package com.learnai.exam;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Historique, statistiques et répétition espacée (boîtes de Leitner) des tentatives d'examen. */
class ExamHistoryTest {

    private static final Instant T0 = Instant.parse("2026-01-01T10:00:00Z");

    private static ExamAttempt attempt(String course, Instant at, int score, boolean passed) {
        return new ExamAttempt(null, "u", course, at, score / 25, 4, score, passed, List.of());
    }

    private static Instant day(int n) {
        return T0.plus(Duration.ofDays(n));
    }

    @Test
    void noAttemptMeansNoStatisticsAndNoReview() {
        ExamHistory h = ExamHistory.of(List.of(), T0);
        assertThat(h.attempts()).isZero();
        assertThat(h.bestScorePercent()).isNull();
        assertThat(h.nextReviewAt()).isNull();
        assertThat(h.reviewDue()).isFalse();
        assertThat(h.recent()).isEmpty();
    }

    @Test
    void statisticsSummariseTheAttempts() {
        ExamHistory h = ExamHistory.of(List.of(attempt("c", day(1), 100, true), attempt("c", day(0), 50, false)),
                day(2));
        assertThat(h.attempts()).isEqualTo(2);
        assertThat(h.passedAttempts()).isEqualTo(1);
        assertThat(h.bestScorePercent()).isEqualTo(100);
        assertThat(h.lastScorePercent()).isEqualTo(100);
        assertThat(h.averageScorePercent()).isEqualTo(75);
        assertThat(h.lastAttemptAt()).isEqualTo(day(1));
        assertThat(h.recent()).extracting(ExamHistory.AttemptView::scorePercent).containsExactly(100, 50);
    }

    @Test
    void aFailedFirstAttemptSchedulesNoReview() {
        assertThat(ExamHistory.of(List.of(attempt("c", T0, 25, false)), day(10)).nextReviewAt()).isNull();
    }

    @Test
    void reviewsDoneOnTimeSpaceTheNextOnesOut() {
        List<ExamAttempt> attempts = new ArrayList<>(List.of(attempt("c", T0, 100, true)));
        assertThat(ExamHistory.of(attempts, T0).nextReviewAt()).isEqualTo(day(1));
        attempts.add(attempt("c", day(1), 100, true));
        assertThat(ExamHistory.of(attempts, day(1)).nextReviewAt()).isEqualTo(day(4)); // +3 j
        attempts.add(attempt("c", day(5), 75, true));
        ExamHistory h = ExamHistory.of(attempts, day(5));
        assertThat(h.reviewLevel()).isEqualTo(3);
        assertThat(h.nextReviewAt()).isEqualTo(day(12)); // +7 j
        assertThat(h.reviewDue()).isFalse();
        assertThat(ExamHistory.of(attempts, day(12)).reviewDue()).isTrue();
    }

    @Test
    void anEarlyRetakeDoesNotPromoteAndAFailureStartsAgainTheNextDay() {
        List<ExamAttempt> attempts = new ArrayList<>(List.of(attempt("c", T0, 100, true),
                attempt("c", T0.plusSeconds(60), 100, true))); // repassé tout de suite
        ExamHistory early = ExamHistory.of(attempts, T0);
        assertThat(early.reviewLevel()).isEqualTo(1);
        assertThat(early.nextReviewAt()).isEqualTo(day(1));

        attempts.add(attempt("c", day(2), 50, false));
        ExamHistory failed = ExamHistory.of(attempts, day(2));
        assertThat(failed.reviewLevel()).isZero();
        assertThat(failed.nextReviewAt()).isEqualTo(day(3));
    }

    @Test
    void theIntervalStopsGrowingAtTheLastBox() {
        List<ExamAttempt> attempts = new ArrayList<>();
        Instant at = T0;
        for (int i = 0; i < 10; i++) {
            attempts.add(attempt("c", at, 100, true));
            at = ExamHistory.of(attempts, at).nextReviewAt();
        }
        ExamHistory h = ExamHistory.of(attempts, at);
        assertThat(h.reviewLevel()).isEqualTo(ExamHistory.REVIEW_INTERVALS.size());
        assertThat(Duration.between(h.lastAttemptAt(), h.nextReviewAt())).isEqualTo(Duration.ofDays(120));
        assertThat(h.recent()).hasSize(ExamHistory.RECENT_ATTEMPTS);
    }

    @Test
    void theReviewScheduleSummarisesTheHistory() {
        ExamReviewSchedule passed = ExamReviewSchedule.of("u", "a",
                ExamHistory.of(List.of(attempt("a", T0, 100, true)), day(2)));
        assertThat(passed.id()).isEqualTo("u|a");
        assertThat(passed.dueAt()).isEqualTo(day(1));
        assertThat(passed.lastScorePercent()).isEqualTo(100);
        assertThat(passed.lastAttemptAt()).isEqualTo(T0);
        assertThat(passed.reviewLevel()).isEqualTo(1);
        ExamReviewSchedule failed = ExamReviewSchedule.of("u", "c",
                ExamHistory.of(List.of(attempt("c", T0, 25, false)), day(2)));
        assertThat(failed.dueAt()).isNull(); // jamais réussi : pas de révision
    }

    // --- Délai après un échec (story #23) ---

    @Test
    void aFailedLastAttemptBlocksARetryForThirtyMinutes() {
        List<ExamAttempt> failed = List.of(attempt("c", T0, 40, false));
        assertThat(ExamHistory.RETRY_DELAY).isEqualTo(java.time.Duration.ofMinutes(30)); // story #42
        assertThat(ExamHistory.of(failed, T0).retryAvailableAt()).isEqualTo(T0.plusSeconds(1800));
        assertThat(ExamHistory.of(failed, T0.plusSeconds(1799)).retryAvailableAt()).isEqualTo(T0.plusSeconds(1800));
        assertThat(ExamHistory.of(failed, T0.plusSeconds(1800)).retryAvailableAt()).isNull();
        assertThat(ExamHistory.of(failed, T0).retryDelaySeconds()).isEqualTo(1800);
        assertThat(ExamHistory.of(failed, T0, java.time.Duration.ZERO).retryAvailableAt()).isNull();
    }

    /** Dette « délai figé » : l'historique porte le délai configuré, affiché tel quel par l'interface. */
    @Test
    void theHistoryCarriesTheConfiguredRetryDelay() {
        List<ExamAttempt> failed = List.of(attempt("c", T0, 40, false));
        assertThat(ExamHistory.of(failed, T0).retryDelaySeconds()).isEqualTo(1800);
        ExamHistory longer = ExamHistory.of(failed, T0, java.time.Duration.ofMinutes(25));
        assertThat(longer.retryDelaySeconds()).isEqualTo(1500);
        assertThat(longer.retryAvailableAt()).isEqualTo(T0.plusSeconds(1500));
        assertThat(ExamHistory.of(List.of(), T0, java.time.Duration.ZERO).retryDelaySeconds()).isZero();
    }

    @Test
    void aPassedLastAttemptOrNoAttemptAllowsAnImmediateRetry() {
        assertThat(ExamHistory.of(List.of(), T0).retryAvailableAt()).isNull();
        assertThat(ExamHistory.of(List.of(attempt("c", T0, 40, false), attempt("c", T0.plusSeconds(60), 100, true)),
                T0.plusSeconds(61)).retryAvailableAt()).isNull();
        // Seule la DERNIÈRE tentative compte.
        assertThat(ExamHistory.of(List.of(attempt("c", T0, 100, true), attempt("c", T0.plusSeconds(60), 0, false)),
                T0.plusSeconds(61)).retryAvailableAt()).isEqualTo(T0.plusSeconds(1860));
    }
}
