package com.learnai.placement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;

class PlacementQuestionnairesTest {

    private static PlacementQuestionnaire questionnaire(String roadmapId) {
        return new PlacementQuestionnaire(roadmapId, PlacementAnswers.DEFINITION, "v-" + roadmapId);
    }

    @Test
    void theRoadmapOfAQuestionnaireIsItsFileName() {
        assertThat(PlacementQuestionnaire.roadmapIdOf(new ClassPathResource("placement/ai-engineer.json")))
                .isEqualTo("ai-engineer");
        assertThatThrownBy(() -> PlacementQuestionnaire.roadmapIdOf(new ByteArrayResource(new byte[0])))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void questionnairesAreFoundByRoadmapWithTheDefaultForAMissingParameter() {
        PlacementQuestionnaires all = new PlacementQuestionnaires(Map.of(
                "ai-engineer", questionnaire("ai-engineer"), "data", questionnaire("data")));

        assertThat(all.find(null)).containsSame(all.defaultQuestionnaire());
        assertThat(all.find(" ")).containsSame(all.defaultQuestionnaire());
        assertThat(all.require("data").version()).isEqualTo("v-data");
        assertThat(all.find("other")).isEmpty();
        assertThatThrownBy(() -> all.require("other")).isInstanceOf(PlacementQuestionnaireNotFoundException.class);
    }

    @Test
    void theDefaultRoadmapQuestionnaireIsRequired() {
        assertThatThrownBy(() -> new PlacementQuestionnaires(Map.of("data", questionnaire("data"))))
                .hasMessageContaining("default roadmap");
    }

    @Test
    void theResultKeyIsUniformForEveryRoadmap() {
        assertThat(PlacementResult.key("u1", null)).isEqualTo("u1|ai-engineer");
        assertThat(PlacementResult.key("u1", " ")).isEqualTo("u1|ai-engineer");
        assertThat(PlacementResult.key("u1", "ai-engineer")).isEqualTo("u1|ai-engineer");
        assertThat(PlacementResult.key("u1", "data")).isEqualTo("u1|data");
        assertThat(PlacementResult.userIdOf("u1|data")).isEqualTo("u1");
        assertThat(PlacementResult.userIdOf("u1")).isEqualTo("u1");
    }
}
