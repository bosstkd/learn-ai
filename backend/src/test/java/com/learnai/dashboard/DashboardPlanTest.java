package com.learnai.dashboard;

import static org.assertj.core.api.Assertions.assertThat;

import com.learnai.roadmap.RoadmapResponse;
import com.learnai.roadmap.RoadmapResponse.CourseView;
import com.learnai.roadmap.RoadmapResponse.Progress;
import com.learnai.roadmap.RoadmapResponse.StepView;
import com.learnai.roadmap.Status;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Story #44 : modules validés, prochaine leçon et action principale (calculs purs). */
class DashboardPlanTest {

    private static CourseView course(String id, Status status) {
        return new CourseView(id, 1, "Title " + id, "", 10, status, false);
    }

    private static CourseView started(String id, int lastSection) {
        return new CourseView(id, 1, "Title " + id, "", 10, Status.IN_PROGRESS, false, null, lastSection, 1, 4);
    }

    private static StepView step(String id, Status status, CourseView... courses) {
        return new StepView(id, 1, "Step " + id, "", status, Progress.of(0, courses.length), List.of(courses),
                List.of());
    }

    private static RoadmapResponse roadmap(RoadmapResponse.Resume resume, StepView... steps) {
        return new RoadmapResponse("r", "Roadmap", "", Progress.of(0, 0), List.of(steps), null, null, true,
                List.of(), 0, resume);
    }

    @Test
    void countsValidatedModulesAndIgnoresModulesWithoutCourses() {
        RoadmapResponse r = roadmap(null,
                step("a", Status.VALIDATED, course("a1", Status.VALIDATED)),
                step("b", Status.IN_PROGRESS, course("b1", Status.VALIDATED), course("b2", Status.AVAILABLE)),
                step("empty", Status.AVAILABLE),
                step("c", Status.LOCKED, course("c1", Status.LOCKED)));
        assertThat(DashboardPlan.modules(r)).isEqualTo(new DashboardPlan.ModuleProgress(1, 3, 33));
        assertThat(DashboardPlan.modules(roadmap(null))).isEqualTo(new DashboardPlan.ModuleProgress(0, 0, 0));
    }

    @Test
    void theNextLessonIsTheResumePointFirst() {
        RoadmapResponse r = roadmap(new RoadmapResponse.Resume("b2", "Title b2", "b", 3, 2, 5),
                step("a", Status.AVAILABLE, course("a1", Status.AVAILABLE)),
                step("b", Status.AVAILABLE, course("b2", Status.IN_PROGRESS)));
        assertThat(DashboardPlan.nextLesson(r)).isEqualTo(new DashboardAction(
                DashboardAction.Kind.CONTINUE_COURSE, "b2", "Title b2", "b", 3, 0));
    }

    @Test
    void otherwiseTheFirstOpenCourseInRoadmapOrder() {
        RoadmapResponse r = roadmap(null,
                step("a", Status.VALIDATED, course("a1", Status.VALIDATED)),
                step("b", Status.AVAILABLE, course("b1", Status.AVAILABLE), course("b2", Status.AVAILABLE)));
        assertThat(DashboardPlan.nextLesson(r)).isEqualTo(new DashboardAction(
                DashboardAction.Kind.START_COURSE, "b1", "Title b1", "b", null, 0));

        RoadmapResponse startedOnly = roadmap(null, step("a", Status.IN_PROGRESS, started("a1", 2)));
        assertThat(DashboardPlan.nextLesson(startedOnly).kind()).isEqualTo(DashboardAction.Kind.CONTINUE_COURSE);
        assertThat(DashboardPlan.nextLesson(startedOnly).section()).isEqualTo(2);
    }

    @Test
    void aCompletedOrBlockedRoadmapHasNoLesson() {
        assertThat(DashboardPlan.nextLesson(roadmap(null,
                step("a", Status.VALIDATED, course("a1", Status.VALIDATED)))).kind())
                .isEqualTo(DashboardAction.Kind.ROADMAP_COMPLETED);
        assertThat(DashboardPlan.nextLesson(roadmap(null,
                step("a", Status.LOCKED, course("a1", Status.LOCKED)))).kind())
                .isEqualTo(DashboardAction.Kind.OPEN_ROADMAP);
        assertThat(DashboardPlan.nextLesson(roadmap(null)).kind()).isEqualTo(DashboardAction.Kind.OPEN_ROADMAP);
    }

    @Test
    void todaysReviewsComeBeforeTheNextLesson() {
        DashboardAction lesson = new DashboardAction(DashboardAction.Kind.START_COURSE, "b1", "B", "b", null, 0);
        RoadmapResponse.DueReview due = new RoadmapResponse.DueReview("a1", "Title a1", Instant.EPOCH, 60);

        assertThat(DashboardPlan.primary(4, 1, due, lesson)).isEqualTo(new DashboardAction(
                DashboardAction.Kind.REVIEW_FLASHCARDS, null, null, null, null, 4));
        assertThat(DashboardPlan.primary(0, 2, due, lesson)).isEqualTo(new DashboardAction(
                DashboardAction.Kind.REVIEW_EXAM, "a1", "Title a1", null, null, 2));
        assertThat(DashboardPlan.primary(0, 0, null, lesson)).isSameAs(lesson);
    }
}
