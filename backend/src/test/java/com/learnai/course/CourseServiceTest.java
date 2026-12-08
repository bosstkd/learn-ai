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
import java.util.function.Function;
import org.junit.jupiter.api.Test;

class CourseServiceTest {

    private static final Prerequisite MISSING = new Prerequisite("s1", "First", "c12", "Course c12");

    private static final RoadmapResponse ROADMAP = new RoadmapResponse("r", "Roadmap", "desc", Progress.of(1, 4),
            List.of(
                    new StepView("s1", 1, "First", "d1", Status.IN_PROGRESS, Progress.of(1, 2),
                            List.of(course("c11", 1, Status.VALIDATED), course("c12", 2, Status.AVAILABLE)), List.of()),
                    new StepView("s2", 2, "Second", "d2", Status.LOCKED, Progress.of(0, 2),
                            List.of(course("c21", 1, Status.LOCKED), course("c22", 2, Status.VALIDATED)),
                            List.of(MISSING))), null);

    private static final List<CourseSection> SECTIONS = List.of(
            new CourseSection(1, "Intro", "Hello.\n", 2, 1), new CourseSection(2, "Next", "World.\n", 2, 3));

    /** Contenu disponible pour c12 uniquement ; mémorise les cours dont le contenu a été lu. */
    private final List<String> loaded = new java.util.ArrayList<>();
    private final Function<String, List<CourseSection>> content = id -> {
        loaded.add(id);
        return id.equals("c12") ? SECTIONS : List.of();
    };

    private CourseResponse find(String id) {
        return CourseService.find(ROADMAP, id, content);
    }

    private static CourseView course(String id, int order, Status status) {
        return new CourseView(id, order, "Course " + id, "summary", 30, status, false);
    }

    @Test
    void accessibleCoursesAreReturnedWithTheirStep() {
        assertThat(find("c12")).isEqualTo(new CourseResponse("c12", "s1", "First", 2, "Course c12", "summary", 30,
                Status.AVAILABLE, SECTIONS));
        assertThat(find("c11").status()).isEqualTo(Status.VALIDATED);
    }

    @Test
    void theReadingPositionIsKeptOnlyIfTheSectionStillExists() {
        CourseResponse course = find("c12");
        int first = SECTIONS.get(0).order();
        assertThat(course.lastSection()).isNull();
        assertThat(course.withLastSection(first).lastSection()).isEqualTo(first);
        assertThat(course.withLastSection(999).lastSection()).isNull();
        assertThat(course.withLastSection(null).lastSection()).isNull();
        assertThat(find("c11").withLastSection(1).lastSection()).isNull(); // cours sans contenu
        // Story #110 : le défilement suit la section ; perdu avec elle.
        assertThat(course.withPosition(first, 40).lastSectionScroll()).isEqualTo(40);
        assertThat(course.withPosition(999, 40).lastSectionScroll()).isNull();
        assertThat(course.withLastSection(first).lastSectionScroll()).isNull();
        // Story #112 : l'ancre de lecture suit aussi la section.
        ReadingAnchor anchor = new ReadingAnchor(4, "0a1b2c3d", 30);
        assertThat(course.withPosition(first, 40, anchor).lastSectionAnchor()).isEqualTo(anchor);
        assertThat(course.withPosition(999, 40, anchor).lastSectionAnchor()).isNull();
        assertThat(course.withPosition(java.util.Optional.of(new LearnerCoursePositions.Position(first, 40, anchor)))
                .lastSectionAnchor()).isEqualTo(anchor);
        assertThat(ReadingAnchor.of(null, "0a1b2c3d", 30)).isNull();
        assertThat(ReadingAnchor.of(2, null, null)).isEqualTo(new ReadingAnchor(2, null, 0));
    }

    @Test
    void courseWithoutWrittenContentHasNoSections() {
        CourseResponse course = find("c11");
        assertThat(course.sections()).isEmpty();
    }

    @Test
    void lockedCourseIsRefusedWithTheMissingPrerequisites() {
        assertThatThrownBy(() -> find("c21"))
                .isInstanceOf(CourseLockedException.class)
                .satisfies(e -> assertThat(((CourseLockedException) e).getMissingPrerequisites())
                        .containsExactly(MISSING));
        assertThat(loaded).as("content of a locked course is never read").isEmpty();
    }

    @Test
    void courseAlreadyValidatedRemainsAccessibleInALockedStep() {
        // Story #54 : un cours seulement commencé d'un module verrouillé est LOCKED (RoadmapService.build).
        assertThat(find("c22").status()).isEqualTo(Status.VALIDATED);
    }

    @Test
    void unknownCourseIsNotFound() {
        assertThatThrownBy(() -> find("nope")).isInstanceOf(CourseNotFoundException.class);
    }

    /** Story #94 : sections projetées -> points clés, triées par numéro ; section sans encadré = liste vide. */
    @Test
    void takeawaysAreSortedBySectionAndToleratePartialDocuments() {
        List<CourseTakeaways.SectionTakeaways> takeaways = CourseService.takeaways(List.of(
                new org.bson.Document("order", 2).append("title", "Two").append("keyTakeaways", List.of("b")),
                new org.bson.Document("order", 1).append("title", "One")));
        assertThat(takeaways).containsExactly(
                new CourseTakeaways.SectionTakeaways(1, "One", List.of()),
                new CourseTakeaways.SectionTakeaways(2, "Two", List.of("b")));
    }
}
