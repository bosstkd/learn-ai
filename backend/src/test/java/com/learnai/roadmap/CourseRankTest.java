package com.learnai.roadmap;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * Story #114 : rangs des cours après le chargement des fichiers ({@link RoadmapSeeder#rankCourses}) : un cours créé en
 * ligne suit les cours du fichier de son étape, même si le fichier en ajoute un plus tard ; jamais deux cours au même
 * rang ; versions de fichier ({@link FileVersions}).
 */
class CourseRankTest {

    private static Course file(String id, String step, int order) {
        return Course.fromFile(id, "r", step, order, id, "", FileVersions.course(step, id, ""));
    }

    private static Course online(String id, String step, int order) {
        return Course.online(id, "r", step, order, id, "", true, true);
    }

    private static Map<String, Integer> ranks(List<Course> courses) {
        return courses.stream().collect(Collectors.toMap(Course::getId, Course::getOrder));
    }

    @Test
    void aCourseCreatedOnlineMovesAfterACourseLaterAddedByTheFiles() {
        // créé en ligne au rang 3 de « s » (après a, b) ; le fichier ajoute ensuite « c », lui aussi au rang 3
        List<Course> ranked = RoadmapSeeder.rankCourses(
                List.of(file("a", "s", 1), file("b", "s", 2), file("c", "s", 3), file("x", "t", 1)),
                List.of(online("new", "s", 3)));
        assertThat(ranks(ranked)).containsExactlyInAnyOrderEntriesOf(Map.of("a", 1, "b", 2, "c", 3, "new", 4, "x", 1));
        assertThat(ranked.stream().filter(c -> c.getId().equals("new")).findFirst().orElseThrow().isEditedOnline())
                .as("only the rank changes").isTrue();
    }

    @Test
    void onlineCoursesKeepTheirRelativeOrderAndTiesAreBrokenById() {
        List<Course> ranked = RoadmapSeeder.rankCourses(List.of(file("a", "s", 1)),
                List.of(online("z", "s", 2), online("m", "s", 2), online("first", "s", 1), online("solo", "new", 7)));
        assertThat(ranks(ranked)).containsExactlyInAnyOrderEntriesOf(
                Map.of("a", 1, "first", 2, "m", 3, "z", 4, "solo", 1));
    }

    @Test
    void aFileCourseMovedOnlineToAnotherStepIsRankedInItsNewStep() {
        Course moved = Course.online("b", "r", "t", 5, "b", "", true, false);
        List<Course> ranked = RoadmapSeeder.rankCourses(List.of(file("a", "s", 1), moved, file("x", "t", 1)),
                List.of());
        assertThat(ranks(ranked)).containsExactlyInAnyOrderEntriesOf(Map.of("a", 1, "b", 1, "x", 2));
    }

    @Test
    void fileVersionsDistinguishWhatTheFileDescribes() {
        assertThat(FileVersions.course("s", "T", "S")).hasSize(64).isEqualTo(FileVersions.course("s", "T", "S"))
                .isNotEqualTo(FileVersions.course("s", "T", "S2")).isNotEqualTo(FileVersions.course("t", "T", "S"));
        assertThat(FileVersions.step("T", "D", null)).isNotEqualTo(FileVersions.step("T", "D", List.of()));
        assertThat(FileVersions.markdown("a\r\nb")).isEqualTo(FileVersions.markdown("a\nb"));
        Course edited = Course.online("a", "r", "s", 1, "A", "", true, false)
                .keepingFileVersions(file("a", "s", 1).withPendingFileVersion("p"));
        assertThat(edited.getFileSha256()).isEqualTo(FileVersions.course("s", "a", ""));
        assertThat(edited.getPendingFileSha256()).isEqualTo("p");
        Course reverted = edited.revertedToFile();
        assertThat(reverted.isEditedOnline()).isFalse();
        assertThat(reverted.getPendingFileSha256()).isNull();
        assertThat(reverted.isPublished()).isTrue();
        assertThat(edited.withOrder(4).getFileSha256()).isEqualTo(edited.getFileSha256());
    }

    // --- Story #115 : élément modifié en ligne sans version de fichier connue ---

    @Test
    void anElementWithoutAKnownFileVersionTakesTheCurrentFileAsItsBase() {
        FileVersions.Tracking legacy = FileVersions.track(null, "file-v2");
        assertThat(legacy.fileSha256()).isEqualTo("file-v2");
        assertThat(legacy.pendingFileSha256()).as("not reported as newer").isNull();
        assertThat(legacy.baselineAdopted()).isTrue();

        assertThat(FileVersions.track("file-v2", "file-v2"))
                .isEqualTo(new FileVersions.Tracking("file-v2", null, false));
        assertThat(FileVersions.track("file-v1", "file-v2"))
                .isEqualTo(new FileVersions.Tracking("file-v1", "file-v2", false));
        Course course = Course.online("c", "r", "s", 1, "T", "S", true, false).withPendingFileVersion("old");
        Course tracked = course.withFileTracking(legacy);
        assertThat(tracked.getFileSha256()).isEqualTo("file-v2");
        assertThat(tracked.getPendingFileSha256()).isNull();
        assertThat(tracked.isEditedOnline()).isTrue();
    }
}
