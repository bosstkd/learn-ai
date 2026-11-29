package com.learnai.course;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.learnai.roadmap.RoadmapResponse;
import com.learnai.roadmap.RoadmapResponse.CourseView;
import com.learnai.roadmap.RoadmapResponse.Prerequisite;
import com.learnai.roadmap.RoadmapResponse.Progress;
import com.learnai.roadmap.RoadmapResponse.StepView;
import com.learnai.roadmap.Status;
import java.util.List;
import org.junit.jupiter.api.Test;

class CourseServiceTest {

    private static final Prerequisite MISSING = new Prerequisite("s1", "First", "c12", "Course c12");

    private static final RoadmapResponse ROADMAP = new RoadmapResponse("r", "Roadmap", "desc", Progress.of(1, 4),
            List.of(
                    new StepView("s1", 1, "First", "d1", Status.IN_PROGRESS, Progress.of(1, 2),
                            List.of(course("c11", 1, Status.VALIDATED), course("c12", 2, Status.AVAILABLE)), List.of()),
                    new StepView("s2", 2, "Second", "d2", Status.LOCKED, Progress.of(0, 2),
                            List.of(course("c21", 1, Status.LOCKED), course("c22", 2, Status.IN_PROGRESS)),
                            List.of(MISSING))));

    private static CourseView course(String id, int order, Status status) {
        return new CourseView(id, order, "Course " + id, "summary", 30, status);
    }

    @Test
    void accessibleCoursesAreReturnedWithTheirStep() {
        assertThat(CourseService.find(ROADMAP, "c12"))
                .isEqualTo(new CourseResponse("c12", "s1", "First", 2, "Course c12", "summary", 30, Status.AVAILABLE));
        assertThat(CourseService.find(ROADMAP, "c11").status()).isEqualTo(Status.VALIDATED);
    }

    @Test
    void lockedCourseIsRefusedWithTheMissingPrerequisites() {
        assertThatThrownBy(() -> CourseService.find(ROADMAP, "c21"))
                .isInstanceOf(CourseLockedException.class)
                .satisfies(e -> assertThat(((CourseLockedException) e).getMissingPrerequisites())
                        .containsExactly(MISSING));
    }

    @Test
    void courseAlreadyStartedRemainsAccessibleInALockedStep() {
        assertThat(CourseService.find(ROADMAP, "c22").status()).isEqualTo(Status.IN_PROGRESS);
    }

    @Test
    void unknownCourseIsNotFound() {
        assertThatThrownBy(() -> CourseService.find(ROADMAP, "nope")).isInstanceOf(CourseNotFoundException.class);
    }
}
