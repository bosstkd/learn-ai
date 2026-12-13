package com.learnai.activity;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.Date;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Story #156 : dates lues par la reconstitution (une date ou un tableau de dates). */
class LearningDaysRebuildTest {

    private static final Instant SINCE = Instant.parse("2026-12-10T00:00:00Z");

    @Test
    void aSingleDateOrEveryRecentDateOfAnArrayIsRead() {
        Instant old = Instant.parse("2026-12-01T12:00:00Z");
        Instant recent = Instant.parse("2026-12-11T12:00:00Z");
        assertThat(LearningDaysRebuild.datesOf(Date.from(recent), SINCE)).containsExactly(recent);
        assertThat(LearningDaysRebuild.datesOf(Date.from(old), SINCE)).isEmpty();
        assertThat(LearningDaysRebuild.datesOf(List.of(Date.from(old), Date.from(recent), "x"), SINCE))
                .containsExactly(recent);
        assertThat(LearningDaysRebuild.datesOf(List.of(Date.from(old), Date.from(recent)), null))
                .containsExactly(old, recent);
        assertThat(LearningDaysRebuild.datesOf(null, null)).isEmpty();
    }
}
