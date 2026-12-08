package com.learnai.dashboard;

import static org.assertj.core.api.Assertions.assertThat;

import com.learnai.exam.ExamStatistics;
import org.junit.jupiter.api.Test;

class ExamStatisticsSummaryTest {

    @Test
    void noAttemptHasNoAverage() {
        assertThat(ExamStatistics.Summary.of(0, 0, 0, 0, 0)).isEqualTo(ExamStatistics.Summary.NONE);
        assertThat(ExamStatistics.Summary.NONE.averageScorePercent()).isNull();
    }

    @Test
    void averagesAreRoundedToTheNearestPercent() {
        // 3 tentatives : 60 + 80 + 100 ; meilleurs scores : 80 (cours A) et 100 (cours B) ; 1 sur 3 à 66,67 %.
        ExamStatistics.Summary summary = ExamStatistics.Summary.of(3, 2, 2, 240, 180);
        assertThat(summary.averageScorePercent()).isEqualTo(80);
        assertThat(summary.averageBestScorePercent()).isEqualTo(90);
        assertThat(ExamStatistics.Summary.of(3, 1, 1, 200, 80).averageScorePercent()).isEqualTo(67);
    }
}
