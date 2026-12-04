package com.learnai.course;

import com.learnai.roadmap.CourseDuration;
import com.learnai.roadmap.Status;
import java.util.List;

/**
 * Cours accessible à l'apprenant.
 * {@code durationMinutes} : durée estimée totale du cours (même valeur que dans la roadmap), détaillée dans
 * {@code duration} : lecture des sections, pratique des exemples de code (calculées à partir du contenu) et
 * examen (nombre de questions) ; {@code sections} vide si le contenu n'est pas encore rédigé.
 * {@code readSections} : numéros des sections déjà lues par l'apprenant (story #22 : l'examen exige de toutes les
 * avoir lues). {@code review} : relecture éditoriale de la version actuelle du cours ({@link CourseReviews}) ;
 * l'interface signale un cours pas encore relu par un expert humain.
 */
public record CourseResponse(String id, String stepId, String stepTitle, int order, String title, String summary,
                             int durationMinutes, Status status, List<CourseSection> sections,
                             CourseDuration duration, List<Integer> readSections, CourseReviews.Review review) {

    public CourseResponse {
        duration = duration == null ? CourseDuration.content(durationMinutes, 0) : duration;
        readSections = readSections == null ? List.of() : List.copyOf(readSections);
        review = review == null ? CourseReviews.Review.NONE : review;
    }

    public CourseResponse(String id, String stepId, String stepTitle, int order, String title, String summary,
                          int durationMinutes, Status status, List<CourseSection> sections,
                          CourseDuration duration, List<Integer> readSections) {
        this(id, stepId, stepTitle, order, title, summary, durationMinutes, status, sections, duration, readSections,
                null);
    }

    public CourseResponse(String id, String stepId, String stepTitle, int order, String title, String summary,
                          int durationMinutes, Status status, List<CourseSection> sections,
                          CourseDuration duration) {
        this(id, stepId, stepTitle, order, title, summary, durationMinutes, status, sections, duration, null);
    }

    public CourseResponse withReadSections(List<Integer> read) {
        return new CourseResponse(id, stepId, stepTitle, order, title, summary, durationMinutes, status, sections,
                duration, read, review);
    }

    public CourseResponse withReview(CourseReviews.Review value) {
        return new CourseResponse(id, stepId, stepTitle, order, title, summary, durationMinutes, status, sections,
                duration, readSections, value);
    }

    public CourseResponse(String id, String stepId, String stepTitle, int order, String title, String summary,
                          int durationMinutes, Status status, List<CourseSection> sections) {
        this(id, stepId, stepTitle, order, title, summary, durationMinutes, status, sections, null);
    }
}
