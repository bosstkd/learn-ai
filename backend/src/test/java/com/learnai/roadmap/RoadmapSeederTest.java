package com.learnai.roadmap;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.learnai.roadmap.RoadmapDefinition.CourseDefinition;
import com.learnai.roadmap.RoadmapDefinition.StepDefinition;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Cohérence d'un ensemble de fichiers de roadmap, vérifiée avant toute écriture. */
class RoadmapSeederTest {

    private static RoadmapDefinition roadmap(String id, String stepId, String courseId) {
        return new RoadmapDefinition(id, id + " title", "Description.", List.of(
                new StepDefinition(stepId, "Step", "Step.", List.of(new CourseDefinition(courseId, "Course", "C.")))));
    }

    @Test
    void severalRoadmapsWithDistinctIdsAreAccepted() {
        assertThatCode(() -> RoadmapSeeder.checkTogether(List.of(
                roadmap("ai-engineer", "s1", "c1"), roadmap("data", "s2", "c2")))).doesNotThrowAnyException();
    }

    @Test
    void theDefaultRoadmapIsRequired() {
        assertThatThrownBy(() -> RoadmapSeeder.checkTogether(List.of(roadmap("data", "s2", "c2"))))
                .hasMessageContaining("default roadmap 'ai-engineer'");
    }

    @Test
    void aRoadmapDefinedTwiceIsRejected() {
        assertThatThrownBy(() -> RoadmapSeeder.checkTogether(List.of(
                roadmap("ai-engineer", "s1", "c1"), roadmap("ai-engineer", "s2", "c2"))))
                .hasMessageContaining("Two seed files define the roadmap");
    }

    @Test
    void stepAndCourseIdsMustBeUniqueAcrossRoadmaps() {
        assertThatThrownBy(() -> RoadmapSeeder.checkTogether(List.of(
                roadmap("ai-engineer", "s1", "c1"), roadmap("data", "s1", "c2"))))
                .hasMessageContaining("Step 's1' is defined in several roadmaps");
        assertThatThrownBy(() -> RoadmapSeeder.checkTogether(List.of(
                roadmap("ai-engineer", "s1", "c1"), roadmap("data", "s2", "c1"))))
                .hasMessageContaining("Course 'c1' is defined in several roadmaps");
    }

    @Test
    void anInvalidFileIsRejected() {
        assertThatThrownBy(() -> RoadmapSeeder.checkTogether(List.of(
                roadmap("ai-engineer", "s1", "c1"), new RoadmapDefinition("data", "", "D.", List.of()))))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
