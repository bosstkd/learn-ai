package com.learnai.support;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.roadmap.RoadmapDefinition;
import com.learnai.roadmap.RoadmapDefinition.StepDefinition;
import java.io.InputStream;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

class PerfRoadmapTest {

    @Test
    void hundredModulesKeepTheRealStepsPrerequisitesAndCourses() throws Exception {
        RoadmapDefinition base;
        try (InputStream in = new ClassPathResource("roadmap/ai-engineer.json").getInputStream()) {
            base = new ObjectMapper().readValue(in, RoadmapDefinition.class);
        }
        RoadmapDefinition perf = PerfRoadmap.withCourses(base, 100);

        assertThat(perf.steps().stream().mapToInt(s -> s.courses().size()).sum()).isEqualTo(100);
        assertThat(perf.steps()).extracting(StepDefinition::id)
                .containsExactlyElementsOf(base.steps().stream().map(StepDefinition::id).toList());
        assertThat(perf.steps()).extracting(StepDefinition::prerequisites)
                .containsExactlyElementsOf(base.steps().stream().map(StepDefinition::prerequisites).toList());
        for (int i = 0; i < base.steps().size(); i++) {
            assertThat(perf.steps().get(i).courses()).containsSubsequence(base.steps().get(i).courses());
        }
    }
}
