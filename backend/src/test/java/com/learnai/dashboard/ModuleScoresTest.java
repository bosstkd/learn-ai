package com.learnai.dashboard;

import static org.assertj.core.api.Assertions.assertThat;

import com.learnai.exam.ExamStatistics;
import com.learnai.exam.ExamService;
import com.learnai.flashcard.ReviewSessions;
import com.learnai.roadmap.RoadmapResponse;
import com.learnai.roadmap.Status;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Story #63 : score moyen par module (pur) et durées créditées des examens et des révisions. */
class ModuleScoresTest {

    private static RoadmapResponse.CourseView course(String id, Status status) {
        return new RoadmapResponse.CourseView(id, 1, id, "", 10, status, false, null, null, 0, 0);
    }

    private static RoadmapResponse.StepView step(String id, Status status, RoadmapResponse.CourseView... courses) {
        return new RoadmapResponse.StepView(id, 1, "Step " + id, "", status, RoadmapResponse.Progress.of(0, 0),
                List.of(courses), List.of(), List.of());
    }

    private static RoadmapResponse roadmapOf(List<RoadmapResponse.StepView> steps) {
        return new RoadmapResponse("r", "Roadmap", "", RoadmapResponse.Progress.of(0, 0), steps, null, null, true,
                List.of(), 0, null);
    }

    @Test
    void eachModuleAveragesEveryAttemptOfItsCourses() {
        RoadmapResponse roadmap = roadmapOf(List.of(
                step("a", Status.IN_PROGRESS, course("a1", Status.VALIDATED), course("a2", Status.IN_PROGRESS)),
                step("empty", Status.AVAILABLE),
                step("b", Status.LOCKED, course("b1", Status.LOCKED))));
        List<DashboardPlan.ModuleScore> scores = DashboardPlan.moduleScores(roadmap, List.of(
                new ExamStatistics.CourseScores("a1", 2, 1, 160, 100), // 60 + 100
                new ExamStatistics.CourseScores("a2", 1, 0, 45, 45),
                new ExamStatistics.CourseScores("other-roadmap", 5, 5, 500, 100)));
        assertThat(scores).extracting(DashboardPlan.ModuleScore::stepId).containsExactly("a", "b");
        DashboardPlan.ModuleScore a = scores.get(0);
        assertThat(a.attempts()).isEqualTo(3);
        assertThat(a.passedAttempts()).isEqualTo(1);
        assertThat(a.averageScorePercent()).isEqualTo(68); // 205 / 3 = 68,3
        assertThat(a.validatedCourses()).isEqualTo(1);
        assertThat(a.totalCourses()).isEqualTo(2);
        assertThat(scores.get(1).averageScorePercent()).isNull();
        assertThat(scores.get(1).status()).isEqualTo(Status.LOCKED);
    }

    @Test
    void theGlobalSummaryComesFromThePerCourseAggregates() {
        ExamStatistics.Summary summary = ExamStatistics.summaryOf(List.of(
                new ExamStatistics.CourseScores("a1", 2, 1, 160, 100),
                new ExamStatistics.CourseScores("a2", 1, 0, 40, 40)));
        assertThat(summary).isEqualTo(new ExamStatistics.Summary(3, 1, 2, 67, 70));
        assertThat(ExamStatistics.summaryOf(List.of())).isEqualTo(ExamStatistics.Summary.NONE);
    }

    @Test
    void examAndReviewDurationsAreCapped() {
        Instant drawn = Instant.parse("2026-12-10T10:00:00Z");
        assertThat(ExamService.examDuration(drawn, drawn.plusSeconds(240))).isEqualTo(Duration.ofSeconds(240));
        assertThat(ExamService.examDuration(drawn, drawn.plus(Duration.ofDays(1))))
                .isEqualTo(ExamService.MAX_EXAM_STUDY_TIME);
        assertThat(ExamService.examDuration(drawn, drawn.minusSeconds(1))).isZero();
        assertThat(ExamService.examDuration(null, drawn)).isZero();

        // story #156 : temps crédité note par note
        assertThat(ReviewSessions.ratingDuration(drawn, drawn.plusSeconds(120))).isEqualTo(Duration.ofSeconds(120));
        assertThat(ReviewSessions.ratingDuration(drawn, drawn.plusSeconds(3600)))
                .isEqualTo(Duration.ofSeconds(300)); // une note : au plus 300 s
        assertThat(ReviewSessions.ratingDuration(drawn, drawn.minusSeconds(1))).isZero();
        assertThat(ReviewSessions.ratingDuration(null, drawn)).isZero();
    }
}
