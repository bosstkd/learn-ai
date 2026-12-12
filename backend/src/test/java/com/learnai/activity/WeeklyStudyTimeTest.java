package com.learnai.activity;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Story #63 : assemblage pur de la semaine et plafond des déclarations de lecture. */
class WeeklyStudyTimeTest {

    private static final LocalDate THURSDAY = LocalDate.of(2026, 12, 10);

    @Test
    void theWeekRunsFromMondayToSunday() {
        assertThat(WeeklyStudyTime.weekStart(THURSDAY)).isEqualTo(LocalDate.of(2026, 12, 7));
        assertThat(WeeklyStudyTime.weekStart(LocalDate.of(2026, 12, 7))).isEqualTo(LocalDate.of(2026, 12, 7));
        assertThat(WeeklyStudyTime.weekStart(LocalDate.of(2026, 12, 13))).isEqualTo(LocalDate.of(2026, 12, 7));
    }

    @Test
    void rowsAreSummedPerDayAndPerSourceInsideTheWeekOnly() {
        WeeklyStudyTime week = WeeklyStudyTime.of(THURSDAY, List.of(
                new WeeklyStudyTime.Row("2026-12-07", StudySource.READING, 600),
                new WeeklyStudyTime.Row("2026-12-07", StudySource.EXAM, 300),
                new WeeklyStudyTime.Row("2026-12-10", StudySource.REVIEW, 120),
                new WeeklyStudyTime.Row("2026-12-06", StudySource.READING, 9999), // semaine précédente
                new WeeklyStudyTime.Row("2026-12-14", StudySource.READING, 9999), // semaine suivante
                new WeeklyStudyTime.Row("not-a-day", StudySource.READING, 9999),
                new WeeklyStudyTime.Row("2026-12-08", null, 9999),
                new WeeklyStudyTime.Row("2026-12-08", StudySource.READING, -5)));
        assertThat(week.weekStart()).isEqualTo(LocalDate.of(2026, 12, 7));
        assertThat(week.weekEnd()).isEqualTo(LocalDate.of(2026, 12, 13));
        assertThat(week.totalSeconds()).isEqualTo(1020);
        assertThat(week.days()).hasSize(7);
        assertThat(week.days().get(0).seconds()).isEqualTo(900);
        assertThat(week.days().get(3)).isEqualTo(new WeeklyStudyTime.Day(THURSDAY, 120));
        assertThat(week.days().stream().mapToLong(WeeklyStudyTime.Day::seconds).sum()).isEqualTo(week.totalSeconds());
        assertThat(week.bySource()).containsEntry(StudySource.READING, 600L).containsEntry(StudySource.EXAM, 300L)
                .containsEntry(StudySource.REVIEW, 120L);
    }

    @Test
    void anEmptyWeekHasSevenZeroDaysAndEverySource() {
        WeeklyStudyTime week = WeeklyStudyTime.of(THURSDAY, List.of());
        assertThat(week.totalSeconds()).isZero();
        assertThat(week.days()).hasSize(7).allMatch(d -> d.seconds() == 0);
        assertThat(week.bySource()).hasSize(StudySource.values().length).allSatisfy((k, v) -> assertThat(v).isZero());
    }

    @Test
    void aReadingReportNeverCreditsMoreThanTheElapsedTimeOrTheCap() {
        Instant now = Instant.parse("2026-12-10T10:00:00Z");
        assertThat(StudyTime.creditable(60, null, now)).isEqualTo(60);
        assertThat(StudyTime.creditable(1000, null, now)).isEqualTo(StudyTime.MAX_REPORT_SECONDS);
        assertThat(StudyTime.creditable(60, now.minusSeconds(20), now)).isEqualTo(20);
        assertThat(StudyTime.creditable(60, now.minusSeconds(3600), now)).isEqualTo(60);
        assertThat(StudyTime.creditable(60, now, now)).isZero();
        assertThat(StudyTime.creditable(60, now.plusSeconds(5), now)).isZero(); // horloge en avance
        assertThat(StudyTime.creditable(-3, null, now)).isZero();
    }
}
