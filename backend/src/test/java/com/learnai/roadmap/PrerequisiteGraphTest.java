package com.learnai.roadmap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;

class PrerequisiteGraphTest {

    private static Step step(String id, int order, List<String> prerequisites) {
        return new Step(id, "r", order, "Title " + id, "d", prerequisites);
    }

    @Test
    void undeclaredPrerequisitesDefaultToThePreviousStep() {
        PrerequisiteGraph graph = PrerequisiteGraph.of(List.of(
                new Step("b", "r", 2, "B", "d"), new Step("a", "r", 1, "A", "d"), new Step("c", "r", 3, "C", "d")));
        assertThat(graph.orderedSteps()).extracting(Step::getId).containsExactly("a", "b", "c");
        assertThat(graph.prerequisitesOf("a")).isEmpty();
        assertThat(graph.prerequisitesOf("b")).containsExactly("a");
        assertThat(graph.prerequisitesOf("c")).containsExactly("b");
    }

    @Test
    void explicitPrerequisitesFormADirectedAcyclicGraph() {
        PrerequisiteGraph graph = PrerequisiteGraph.of(List.of(
                step("a", 1, List.of()), step("b", 2, List.of()), step("c", 3, List.of("a", "b")),
                step("d", 4, List.of("a")), step("e", 5, null)));
        assertThat(graph.prerequisitesOf("b")).as("explicit empty list = no prerequisite").isEmpty();
        assertThat(graph.prerequisitesOf("c")).containsExactly("a", "b");
        assertThat(graph.prerequisitesOf("e")).containsExactly("d");
        assertThat(graph.dependentsOf("a")).containsExactly("c", "d");
        assertThat(graph.dependentsOf("e")).isEmpty();
        assertThat(graph.prerequisitesOf("unknown")).isEmpty();
    }

    @Test
    void rejectsUnknownLaterSelfOrDuplicatePrerequisites() {
        assertThatThrownBy(() -> PrerequisiteGraph.of(List.of(step("a", 1, List.of("ghost")))))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("ghost");
        // Une étape postérieure créerait un cycle possible : refusé.
        assertThatThrownBy(() -> PrerequisiteGraph.of(List.of(step("a", 1, List.of("b")), step("b", 2, null))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PrerequisiteGraph.of(List.of(step("a", 1, List.of("a")))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PrerequisiteGraph.of(List.of(step("a", 1, null), step("b", 2, List.of("a", "a")))))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Duplicate prerequisite");
        assertThatThrownBy(() -> PrerequisiteGraph.of(List.of(step("a", 1, null), step("a", 2, null))))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Duplicate step");
    }
}
