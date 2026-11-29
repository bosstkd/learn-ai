package com.learnai.roadmap;

import static org.assertj.core.api.Assertions.assertThat;

import com.learnai.progress.ProgressStatus;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class RoadmapServiceTest {

    private static final Roadmap ROADMAP = new Roadmap("r", "Roadmap", "desc");

    // Étapes volontairement fournies dans le désordre : le tri se fait sur « order ».
    private static final List<Step> STEPS = List.of(
            new Step("s3", "r", 3, "Third", "d3"),
            new Step("s1", "r", 1, "First", "d1"),
            new Step("s2", "r", 2, "Second", "d2"));

    private static final Map<String, List<Course>> COURSES = Map.of(
            "s1", List.of(course("c12", "s1", 2), course("c11", "s1", 1)),
            "s2", List.of(course("c21", "s2", 1), course("c22", "s2", 2)),
            "s3", List.of(course("c31", "s3", 1)));

    private static Course course(String id, String step, int order) {
        return new Course(id, "r", step, order, "Course " + id, "summary", 30);
    }

    private static RoadmapResponse build(Map<String, ProgressStatus> progress) {
        return RoadmapService.build(ROADMAP, STEPS, COURSES, progress);
    }

    private static List<Status> stepStatuses(RoadmapResponse r) {
        return r.steps().stream().map(RoadmapResponse.StepView::status).toList();
    }

    @Test
    void newLearnerHasFirstStepAvailableAndOthersLocked() {
        RoadmapResponse r = build(Map.of());
        assertThat(r.steps()).extracting(RoadmapResponse.StepView::id).containsExactly("s1", "s2", "s3");
        assertThat(r.steps().get(0).courses()).extracting(RoadmapResponse.CourseView::id).containsExactly("c11", "c12");
        assertThat(stepStatuses(r)).containsExactly(Status.AVAILABLE, Status.LOCKED, Status.LOCKED);
        assertThat(r.steps().get(0).courses()).allMatch(c -> c.status() == Status.AVAILABLE);
        assertThat(r.steps().get(1).courses()).allMatch(c -> c.status() == Status.LOCKED);
        assertThat(r.progress()).isEqualTo(new RoadmapResponse.Progress(0, 5, 0));
    }

    @Test
    void startedCourseMakesStepInProgress() {
        RoadmapResponse r = build(Map.of("c11", ProgressStatus.STARTED));
        assertThat(stepStatuses(r)).containsExactly(Status.IN_PROGRESS, Status.LOCKED, Status.LOCKED);
        assertThat(r.steps().get(0).courses().get(0).status()).isEqualTo(Status.IN_PROGRESS);
        assertThat(r.progress().percent()).isZero();
    }

    @Test
    void validatingAllCoursesOfAStepUnlocksTheNextOne() {
        RoadmapResponse r = build(Map.of("c11", ProgressStatus.VALIDATED, "c12", ProgressStatus.VALIDATED));
        assertThat(stepStatuses(r)).containsExactly(Status.VALIDATED, Status.AVAILABLE, Status.LOCKED);
        assertThat(r.steps().get(1).courses()).allMatch(c -> c.status() == Status.AVAILABLE);
        assertThat(r.steps().get(0).progress()).isEqualTo(new RoadmapResponse.Progress(2, 2, 100));
        assertThat(r.progress()).isEqualTo(new RoadmapResponse.Progress(2, 5, 40));
    }

    @Test
    void percentIsRoundedDownAndReaches100OnlyWhenEverythingIsValidated() {
        assertThat(RoadmapResponse.Progress.of(49, 50).percent()).isEqualTo(98);
        assertThat(RoadmapResponse.Progress.of(1, 3).percent()).isEqualTo(33);
        assertThat(RoadmapResponse.Progress.of(0, 0).percent()).isZero();

        Map<String, ProgressStatus> all = Map.of("c11", ProgressStatus.VALIDATED, "c12", ProgressStatus.VALIDATED,
                "c21", ProgressStatus.VALIDATED, "c22", ProgressStatus.VALIDATED, "c31", ProgressStatus.VALIDATED);
        RoadmapResponse r = build(all);
        assertThat(stepStatuses(r)).containsOnly(Status.VALIDATED);
        assertThat(r.progress().percent()).isEqualTo(100);
    }

    @Test
    void progressOnUnknownCoursesIsIgnored() {
        RoadmapResponse r = build(Map.of("removed-course", ProgressStatus.VALIDATED));
        assertThat(r.progress()).isEqualTo(new RoadmapResponse.Progress(0, 5, 0));
    }
}
