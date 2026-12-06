package com.learnai.roadmap;

import static org.assertj.core.api.Assertions.assertThat;

import com.learnai.roadmap.RoadmapResponse.Prerequisite;
import com.learnai.roadmap.RoadmapResponse.RequiredStep;
import com.learnai.roadmap.RoadmapResponse.StepView;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Graphe en losange : A ; B et C requièrent A ; D requiert B et C ; E requiert D et A (prérequis redondant).
 */
class MultiplePrerequisitesTest {

    private static final Roadmap ROADMAP = new Roadmap("r", "Roadmap", "desc");

    private static final List<Step> STEPS = List.of(
            new Step("a", "r", 1, "A", "d", List.of()),
            new Step("b", "r", 2, "B", "d", List.of("a")),
            new Step("c", "r", 3, "C", "d", List.of("a")),
            new Step("d", "r", 4, "D", "d", List.of("b", "c")),
            new Step("e", "r", 5, "E", "d", List.of("d", "a")));

    private static final Map<String, List<Course>> COURSES = Map.of(
            "a", List.of(course("a1", "a", 1)),
            "b", List.of(course("b1", "b", 1), course("b2", "b", 2)),
            "c", List.of(course("c1", "c", 1)),
            "d", List.of(course("d1", "d", 1)),
            "e", List.of(course("e1", "e", 1)));

    private static Course course(String id, String step, int order) {
        return new Course(id, "r", step, order, "Course " + id, "summary", 30);
    }

    private static Map<String, ProgressStatus> validated(String... ids) {
        Map<String, ProgressStatus> progress = new HashMap<>();
        for (String id : ids) {
            progress.put(id, ProgressStatus.VALIDATED);
        }
        return progress;
    }

    private static RoadmapResponse build(Map<String, ProgressStatus> progress) {
        return RoadmapService.build(ROADMAP, STEPS, COURSES, progress);
    }

    private static StepView step(RoadmapResponse r, String id) {
        return r.steps().stream().filter(s -> s.id().equals(id)).findFirst().orElseThrow();
    }

    private static List<Status> statuses(RoadmapResponse r) {
        return r.steps().stream().map(StepView::status).toList();
    }

    private static List<String> missing(RoadmapResponse r, String stepId) {
        return step(r, stepId).missingPrerequisites().stream().map(Prerequisite::courseId).toList();
    }

    @Test
    void validatingAModuleUnlocksAllItsDependentsAtOnce() {
        assertThat(statuses(build(Map.of()))).containsExactly(
                Status.AVAILABLE, Status.LOCKED, Status.LOCKED, Status.LOCKED, Status.LOCKED);
        assertThat(statuses(build(validated("a1")))).containsExactly(
                Status.VALIDATED, Status.AVAILABLE, Status.AVAILABLE, Status.LOCKED, Status.LOCKED);
    }

    @Test
    void moduleWithSeveralPrerequisitesStaysLockedUntilAllAreValidated() {
        RoadmapResponse r = build(validated("a1", "b1", "b2"));
        assertThat(step(r, "d").status()).isEqualTo(Status.LOCKED);
        assertThat(missing(r, "d")).containsExactly("c1");
        assertThat(step(r, "d").courses()).allMatch(c -> c.status() == Status.LOCKED);

        r = build(validated("a1", "c1"));
        assertThat(step(r, "d").status()).isEqualTo(Status.LOCKED);
        assertThat(missing(r, "d")).containsExactly("b1", "b2");

        r = build(validated("a1", "b1", "b2", "c1"));
        assertThat(step(r, "d").status()).isEqualTo(Status.AVAILABLE);
        assertThat(step(r, "d").missingPrerequisites()).isEmpty();
        assertThat(step(r, "e").status()).isEqualTo(Status.LOCKED);
        assertThat(missing(r, "e")).containsExactly("d1");
    }

    @Test
    void missingPrerequisitesAreTheUnionOfEveryBranchWithoutDuplicatesInRoadmapOrder() {
        RoadmapResponse r = build(Map.of());
        assertThat(missing(r, "b")).containsExactly("a1");
        // D : via B (a1, b1, b2) et via C (a1, c1) => a1 une seule fois.
        assertThat(missing(r, "d")).containsExactly("a1", "b1", "b2", "c1");
        assertThat(missing(r, "e")).containsExactly("a1", "b1", "b2", "c1", "d1");

        r = build(validated("a1", "b1"));
        assertThat(missing(r, "e")).containsExactly("b2", "c1", "d1");
    }

    @Test
    void stepViewListsItsDirectPrerequisiteModulesWithTheirState() {
        RoadmapResponse r = build(validated("a1", "c1"));
        assertThat(step(r, "a").prerequisites()).isEmpty();
        assertThat(step(r, "d").prerequisites()).containsExactly(
                new RequiredStep("b", "B", false), new RequiredStep("c", "C", true));
        assertThat(step(r, "e").prerequisites()).containsExactly(
                new RequiredStep("d", "D", false), new RequiredStep("a", "A", true));
    }

    @Test
    void validatedModuleStaysValidatedEvenIfAPrerequisiteIsNot() {
        // Ex. : D validée par positionnement alors que B ne l'est pas.
        RoadmapResponse r = build(validated("a1", "c1", "d1"));
        assertThat(step(r, "d").status()).isEqualTo(Status.VALIDATED);
        assertThat(step(r, "e").status()).isEqualTo(Status.AVAILABLE);
    }

    @Test
    void startedCourseOfALockedModuleIsLockedToo() {
        // Story #54 : un module n'est accessible que si tous ses prérequis sont validés.
        Map<String, ProgressStatus> progress = validated("a1");
        progress.put("d1", ProgressStatus.STARTED);
        RoadmapResponse r = build(progress);
        assertThat(step(r, "d").status()).isEqualTo(Status.LOCKED);
        assertThat(step(r, "d").courses().get(0).status()).isEqualTo(Status.LOCKED);
        assertThat(step(r, "d").missingPrerequisites()).isNotEmpty();
    }

    @Test
    void aValidatedCourseOfAModuleLockedAgainStaysValidatedButItsOtherCoursesAreLocked() {
        Map<String, ProgressStatus> progress = validated("b1");
        progress.put("b2", ProgressStatus.STARTED);
        RoadmapResponse r = build(progress);
        assertThat(step(r, "b").status()).isEqualTo(Status.LOCKED);
        assertThat(step(r, "b").courses()).extracting(RoadmapResponse.CourseView::status)
                .containsExactly(Status.VALIDATED, Status.LOCKED);
        assertThat(missing(r, "b")).containsExactly("a1");
    }
}
