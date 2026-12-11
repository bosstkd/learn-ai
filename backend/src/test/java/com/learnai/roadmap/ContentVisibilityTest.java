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

    /** Story #153 : un module a sa propre publication ; retiré, il est masqué même avec des cours publiés. */
    @Test
    void anUnpublishedModuleIsHiddenWithItsCoursesEvenWhenTheyArePublished() {
        Step a = new Step("a", "r", 1, "A", "");
        Step b = new Step("b", "r", 2, "B", "").withPublished(false);
        Step c = new Step("c", "r", 3, "C", "", List.of("a", "b"));
        List<Course> all = List.of(published("a1", "a"), published("b1", "b"), published("c1", "c"));
        List<Step> visible = RoadmapCatalog.visibleSteps(List.of(a, b, c), all);
        assertThat(visible).extracting(Step::getId).containsExactly("a", "c");
        assertThat(visible.get(1).getPrerequisites()).containsExactly("a");
        assertThat(RoadmapCatalog.servedCourses(visible, all)).extracting(Course::getId).containsExactly("a1", "c1");
        assertThat(b.isPublished()).isFalse();
        assertThat(b.isEditedOnline()).isTrue();
        // l'état survit aux copies du seeder (rang, suivi de fichier) et à une reconstruction par l'admin
        assertThat(b.with(7, List.of()).isPublished()).isFalse();
        assertThat(Step.online("b", "r", 2, "B2", "", List.of(), false).keepingPublication(b).isPublished()).isFalse();
        assertThat(b.withPublished(true).isPublished()).isTrue();
    }

    @Test
    void thePublicationOfAModuleIsReportedForTheAdministration() {
        Step files = new Step("a", "r", 1, "A", "");
        Step online = Step.online("b", "r", 2, "B", "", List.of(), true);
        assertThat(RoadmapCatalog.publicationOf(files, List.of(published("a1", "a"))))
                .isEqualTo(RoadmapCatalog.ModulePublication.PUBLISHED);
        assertThat(RoadmapCatalog.publicationOf(files, List.of())) // étape des fichiers sans cours (story #72)
                .isEqualTo(RoadmapCatalog.ModulePublication.PUBLISHED);
        assertThat(RoadmapCatalog.publicationOf(files, List.of(draft("a1", "a"))))
                .isEqualTo(RoadmapCatalog.ModulePublication.NO_PUBLISHED_COURSE);
        assertThat(RoadmapCatalog.publicationOf(online, List.of()))
                .isEqualTo(RoadmapCatalog.ModulePublication.NO_PUBLISHED_COURSE);
        assertThat(RoadmapCatalog.publicationOf(files.withPublished(false), List.of(published("a1", "a"))))
                .isEqualTo(RoadmapCatalog.ModulePublication.UNPUBLISHED);
    }
}
