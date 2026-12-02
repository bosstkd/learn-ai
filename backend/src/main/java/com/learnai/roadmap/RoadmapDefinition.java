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

    /**
     * {@code durationMinutes} n'est accepté que pour signaler une erreur : la durée d'un cours est calculée à
     * partir de son contenu ({@link CourseDurations}), un fichier qui la renseigne est refusé au chargement.
     */
    public record CourseDefinition(String id, String title, String summary, Integer durationMinutes) {

        public CourseDefinition(String id, String title, String summary) {
            this(id, title, summary, null);
        }
    }
}
