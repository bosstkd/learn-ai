package com.learnai.roadmap;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

/** Story #30 : ce que voient les apprenants d'une structure modifiée en ligne (fonctions pures). */
class ContentVisibilityTest {

    private static Course published(String id, String step) {
        return new Course(id, "r", step, 1, id, "");
    }

    private static Course draft(String id, String step) {
        return Course.online(id, "r", step, 1, id, "", false, true);
    }

    @Test
    void stepsWithoutAnyPublishedCourseAreHiddenAndNoLongerRequired() {
        Step a = new Step("a", "r", 1, "A", "");
        Step draftOnly = new Step("b", "r", 2, "B", "");
        Step c = new Step("c", "r", 3, "C", "", List.of("a", "b"));
        Step d = new Step("d", "r", 4, "D", "");
        List<Step> visible = RoadmapCatalog.visibleSteps(List.of(a, draftOnly, c, d),
                List.of(published("a1", "a"), draft("b1", "b"), published("c1", "c"), published("d1", "d")));
        assertThat(visible).extracting(Step::getId).containsExactly("a", "c", "d");
        assertThat(visible.get(1).getPrerequisites()).containsExactly("a");
        PrerequisiteGraph.of(visible); // reste un graphe valide
    }

    @Test
    void anEmptyStepCreatedOnlineIsHiddenButAnEmptyStepOfTheFilesStays() {
        Step files = new Step("a", "r", 1, "A", "");
        Step online = Step.online("b", "r", 2, "B", "", List.of(), true);
        assertThat(RoadmapCatalog.visibleSteps(List.of(files, online), List.of()))
                .extracting(Step::getId).containsExactly("a");
        assertThat(published("x", "a").isPublished()).isTrue();
        assertThat(draft("x", "a").isPublished()).isFalse();
        assertThat(draft("x", "a").withDuration(CourseDuration.content(5, 0)).isPublished()).isFalse();
    }

    @Test
    void danglingPrerequisitesOfOnlineStepsAreDroppedWhenTheFilesChange() {
        Step a = new Step("a", "r", 1, "A", "");
        Step online = Step.online("o", "r", 2, "O", "", List.of("a", "removed"), true);
        Step file = new Step("f", "r", 3, "F", "", List.of("a"));
        List<Step> result = RoadmapSeeder.withoutDanglingOnlinePrerequisites(List.of(a, online, file));
        assertThat(result.get(1).getPrerequisites()).containsExactly("a");
        assertThat(result.get(1).isEditedOnline()).isTrue();
        assertThat(result.get(2)).isSameAs(file);
    }
}
