package com.learnai.roadmap;

import java.util.List;

/** Contenu d'une roadmap tel que décrit dans le fichier d'initialisation JSON. */
public record RoadmapDefinition(String id, String title, String description, List<StepDefinition> steps) {

    /** {@code prerequisites} : ids d'étapes antérieures à valider ; absent ({@code null}) = étape précédente. */
    public record StepDefinition(String id, String title, String description, List<String> prerequisites,
                                 List<CourseDefinition> courses) {

        public StepDefinition(String id, String title, String description, List<CourseDefinition> courses) {
            this(id, title, description, null, courses);
        }
    }

    public record CourseDefinition(String id, String title, String summary, int durationMinutes) {
    }
}
