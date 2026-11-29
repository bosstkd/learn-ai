package com.learnai.roadmap;

import java.util.List;

/** Contenu d'une roadmap tel que décrit dans le fichier d'initialisation JSON. */
public record RoadmapDefinition(String id, String title, String description, List<StepDefinition> steps) {

    public record StepDefinition(String id, String title, String description, List<CourseDefinition> courses) {
    }

    public record CourseDefinition(String id, String title, String summary, int durationMinutes) {
    }
}
