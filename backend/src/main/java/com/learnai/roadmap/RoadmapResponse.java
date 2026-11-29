package com.learnai.roadmap;

import java.util.List;

/** Roadmap telle que vue par un apprenant : étapes ordonnées, statuts et progression. */
public record RoadmapResponse(String id, String title, String description, Progress progress, List<StepView> steps) {

    /** {@code percent} = cours validés / cours au total, arrondi à l'entier inférieur (100 seulement si tout est validé). */
    public record Progress(int validatedCourses, int totalCourses, int percent) {

        public static Progress of(int validated, int total) {
            return new Progress(validated, total, total == 0 ? 0 : (int) (validated * 100L / total));
        }
    }

    public record StepView(String id, int order, String title, String description, Status status,
                           Progress progress, List<CourseView> courses) {
    }

    public record CourseView(String id, int order, String title, String summary, int durationMinutes,
                             Status status) {
    }
}
