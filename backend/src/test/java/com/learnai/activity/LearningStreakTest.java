package com.learnai.activity;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class LearningStreakTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 6);

    private static LocalDate daysAgo(int n) {
        return TODAY.minusDays(n);
    }

    @Test
    void noActivityMeansNoStreak() {
        LearningStreak streak = LearningStreak.of(List.of(), TODAY);
        assertThat(streak.current()).isZero();
        assertThat(streak.longest()).isZero();
        assertThat(streak.activeToday()).isFalse();
        assertThat(streak.totalActiveDays()).isZero();
        assertThat(streak.lastActiveDay()).isNull();
        assertThat(streak.week()).hasSize(7).noneMatch(LearningStreak.DayActivity::active);
        assertThat(streak.week().get(6).day()).isEqualTo(TODAY);
    }

    @Test
    void consecutiveDaysEndingTodayAreCounted() {
        LearningStreak streak = LearningStreak.of(List.of(TODAY, daysAgo(1), daysAgo(2), daysAgo(4)), TODAY);
        assertThat(streak.current()).isEqualTo(3);
        assertThat(streak.activeToday()).isTrue();
        assertThat(streak.longest()).isEqualTo(3);
        assertThat(streak.totalActiveDays()).isEqualTo(4);
        assertThat(streak.week()).extracting(LearningStreak.DayActivity::active)
                .containsExactly(false, false, true, false, true, true, true);
    }

    @Test
    void aStreakEndingYesterdayIsStillAliveUntilTheEndOfToday() {
        LearningStreak streak = LearningStreak.of(List.of(daysAgo(1), daysAgo(2)), TODAY);
        assertThat(streak.current()).isEqualTo(2);
        assertThat(streak.activeToday()).isFalse();
        assertThat(streak.lastActiveDay()).isEqualTo(daysAgo(1));
    }

    @Test
    void aMissedDayBreaksTheStreakButTheLongestIsKept() {
        LearningStreak streak = LearningStreak.of(
                List.of(daysAgo(2), daysAgo(10), daysAgo(11), daysAgo(12), daysAgo(13)), TODAY);
        assertThat(streak.current()).isZero();
        assertThat(streak.longest()).isEqualTo(4);
    }

    @Test
    void duplicatesAndFutureDaysAreIgnored() {
        LearningStreak streak = LearningStreak.of(List.of(TODAY, TODAY, TODAY.plusDays(1)), TODAY);
        assertThat(streak.current()).isEqualTo(1);
        assertThat(streak.totalActiveDays()).isEqualTo(1);
        assertThat(streak.lastActiveDay()).isEqualTo(TODAY);
    }

    /** Story #113 : le dernier jour reconstitué depuis des traces partielles est signalé (jamais dans le futur). */
    @Test
    void theLastRebuiltDayIsReported() {
        assertThat(LearningStreak.of(List.of(daysAgo(3)), TODAY).rebuiltUntil()).isNull();
        assertThat(LearningStreak.of(List.of(daysAgo(3)), TODAY, daysAgo(3)).rebuiltUntil()).isEqualTo(daysAgo(3));
        assertThat(LearningStreak.of(List.of(), TODAY, TODAY.plusDays(1)).rebuiltUntil()).isNull();
    }
}
