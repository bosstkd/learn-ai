package com.learnai.roadmap;

import static org.assertj.core.api.Assertions.assertThat;

import com.learnai.roadmap.RoadmapResponse.CourseView;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Story #25 : lecture en cours sur la roadmap et point de reprise (fonction pure {@code withActivity}). */
class RoadmapResumeTest {

    private static final Roadmap ROADMAP = new Roadmap("r", "Roadmap", "desc");
    private static final List<Step> STEPS = List.of(new Step("s1", "r", 1, "First", "d1"),
            new Step("s2", "r", 2, "Second", "d2"));
    private static final Map<String, List<Course>> COURSES = Map.of(
            "s1", List.of(course("c11", "s1", 1), course("c12", "s1", 2)),
            "s2", List.of(course("c21", "s2", 1)));
    private static final Instant T = Instant.parse("2026-12-01T10:00:00Z");

    private static Course course(String id, String step, int order) {
        return new Course(id, "r", step, order, "Course " + id, "summary", 30);
    }

    private static RoadmapResponse roadmap(Map<String, ProgressStatus> progress, Map<String, CourseActivity> activity) {
        return RoadmapService.withActivity(RoadmapService.build(ROADMAP, STEPS, COURSES, progress), activity);
    }

    private static CourseView course(RoadmapResponse r, String id) {
        return r.steps().stream().flatMap(s -> s.courses().stream()).filter(c -> c.id().equals(id)).findFirst()
                .orElseThrow();
    }

    @Test
    void withoutActivityThereIsNothingToResume() {
        RoadmapResponse r = roadmap(Map.of(), Map.of());
        assertThat(r.resume()).isNull();
        assertThat(course(r, "c11").lastSection()).isNull();
        assertThat(course(r, "c11").sectionsRead()).isZero();
    }

    @Test
    void eachCourseShowsItsLastSectionAndTheMostRecentOneIsResumed() {
        RoadmapResponse r = roadmap(Map.of("c11", ProgressStatus.STARTED, "c12", ProgressStatus.STARTED), Map.of(
                "c11", new CourseActivity(3, T.plusSeconds(60), 3, 4),
                "c12", new CourseActivity(2, T, 2, 5)));
        assertThat(course(r, "c11").lastSection()).isEqualTo(3);
        assertThat(course(r, "c11").sectionsRead()).isEqualTo(3);
        assertThat(course(r, "c11").totalSections()).isEqualTo(4);
        assertThat(course(r, "c12").lastSection()).isEqualTo(2);
        assertThat(r.resume()).isEqualTo(new RoadmapResponse.Resume("c11", "Course c11", "s1", 3, 3, 4));
        // le reste de la roadmap est inchangé
        assertThat(r.progress()).isEqualTo(RoadmapResponse.Progress.of(0, 3));
        assertThat(r.steps()).extracting(RoadmapResponse.StepView::id).containsExactly("s1", "s2");
    }

    @Test
    void aValidatedCourseKeepsItsLastSectionButIsNotResumed() {
        RoadmapResponse r = roadmap(Map.of("c11", ProgressStatus.VALIDATED, "c12", ProgressStatus.STARTED), Map.of(
                "c11", new CourseActivity(4, T.plusSeconds(60), 4, 4),
                "c12", new CourseActivity(1, T, 1, 5)));
        assertThat(course(r, "c11").lastSection()).isEqualTo(4);
        assertThat(r.resume().courseId()).isEqualTo("c12");
    }

    @Test
    void aCourseLockedAgainIsNotResumed() {
        // c21 est verrouillé (s1 non validé) et n'a pas de statut : une lecture ancienne ne le propose pas
        RoadmapResponse r = roadmap(Map.of(), Map.of("c21", new CourseActivity(2, T, 2, 3)));
        assertThat(course(r, "c21").status()).isEqualTo(Status.LOCKED);
        assertThat(r.resume()).isNull();
    }
}
