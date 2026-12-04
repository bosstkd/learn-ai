package com.learnai.support;

import com.learnai.roadmap.RoadmapDefinition;
import com.learnai.roadmap.RoadmapDefinition.CourseDefinition;
import com.learnai.roadmap.RoadmapDefinition.StepDefinition;
import java.util.ArrayList;
import java.util.List;

/**
 * Roadmap des tests de performance : la vraie roadmap (étapes, prérequis, cours) complétée par des cours
 * supplémentaires, répartis entre les étapes, jusqu'à {@code total} modules. Même construction que
 * {@code e2e/generate-roadmap.mjs} (test navigateur).
 */
public final class PerfRoadmap {

    private PerfRoadmap() {
    }

    public static RoadmapDefinition withCourses(RoadmapDefinition base, int total) {
        List<List<CourseDefinition>> courses = new ArrayList<>();
        base.steps().forEach(s -> courses.add(new ArrayList<>(s.courses())));
        int count = courses.stream().mapToInt(List::size).sum();
        for (int i = 0; count < total; i++, count++) {
            int step = i % courses.size();
            String stepId = base.steps().get(step).id();
            courses.get(step).add(new CourseDefinition(stepId + "-extra-" + i, "Extra course " + i, "Load test course."));
        }
        List<StepDefinition> steps = new ArrayList<>();
        for (int i = 0; i < base.steps().size(); i++) {
            StepDefinition s = base.steps().get(i);
            steps.add(new StepDefinition(s.id(), s.title(), s.description(), s.prerequisites(), courses.get(i)));
        }
        return new RoadmapDefinition(base.id(), base.title(), base.description(), steps);
    }
}
