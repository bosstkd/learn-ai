package com.learnai.progress;

import static org.assertj.core.api.Assertions.assertThat;

import com.learnai.progress.CourseValidation.UnlockedStep;
import com.learnai.roadmap.RoadmapResponse;
import com.learnai.roadmap.RoadmapResponse.Progress;
import com.learnai.roadmap.RoadmapResponse.StepView;
import com.learnai.roadmap.Status;
import java.util.List;
import org.junit.jupiter.api.Test;

class ProgressServiceTest {

    private static StepView step(String id, Status status) {
        return new StepView(id, 1, "Title " + id, "d", status, Progress.of(0, 1), List.of(), List.of());
    }

    private static RoadmapResponse roadmap(StepView... steps) {
        return new RoadmapResponse("r", "R", "d", Progress.of(0, 1), List.of(steps), null);
    }

    @Test
    void reportsTheModulesThatWereLockedBeforeAndAreAccessibleAfter() {
        RoadmapResponse before = roadmap(step("a", Status.IN_PROGRESS), step("b", Status.LOCKED),
                step("c", Status.LOCKED), step("d", Status.LOCKED));
        RoadmapResponse after = roadmap(step("a", Status.VALIDATED), step("b", Status.AVAILABLE),
                step("c", Status.IN_PROGRESS), step("d", Status.LOCKED));
        assertThat(ProgressService.diff(before, after, "a1", "a")).isEqualTo(new CourseValidation("a1", "a", true,
                List.of(new UnlockedStep("b", "Title b"), new UnlockedStep("c", "Title c"))));
    }

    @Test
    void nothingIsUnlockedWhileTheModuleIsIncomplete() {
        RoadmapResponse before = roadmap(step("a", Status.AVAILABLE), step("b", Status.LOCKED));
        RoadmapResponse after = roadmap(step("a", Status.IN_PROGRESS), step("b", Status.LOCKED));
        CourseValidation result = ProgressService.diff(before, after, "a1", "a");
        assertThat(result.stepValidated()).isFalse();
        assertThat(result.unlockedSteps()).isEmpty();
    }
}
