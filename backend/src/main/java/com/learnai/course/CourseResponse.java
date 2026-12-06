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
 * {@code lastSection} (story #55) : position de lecture = dernière section ouverte par l'apprenant (section qui
 * existe encore dans le cours), {@code null} s'il n'a encore rien ouvert ; l'interface rouvre le cours à cette
 * section. {@code lastSectionScroll} (story #110) : défilement dans cette section (pourcentage 0..100 de sa
 * hauteur ; null = haut, ou pas de position) : l'interface y ramène la page.
 */
public record CourseResponse(String id, String stepId, String stepTitle, int order, String title, String summary,
                             int durationMinutes, Status status, List<CourseSection> sections,
                             CourseDuration duration, List<Integer> readSections, CourseReviews.Review review,
                             Integer lastSection, Integer lastSectionScroll) {

    public CourseResponse {
        lastSectionScroll = lastSection == null ? null : lastSectionScroll;
        duration = duration == null ? CourseDuration.content(durationMinutes, 0) : duration;
        readSections = readSections == null ? List.of() : List.copyOf(readSections);
        review = review == null ? CourseReviews.Review.NONE : review;
    }

    public CourseResponse(String id, String stepId, String stepTitle, int order, String title, String summary,
                          int durationMinutes, Status status, List<CourseSection> sections,
                          CourseDuration duration, List<Integer> readSections, CourseReviews.Review review,
                          Integer lastSection) {
        this(id, stepId, stepTitle, order, title, summary, durationMinutes, status, sections, duration, readSections,
                review, lastSection, null);
    }

    public CourseResponse(String id, String stepId, String stepTitle, int order, String title, String summary,
                          int durationMinutes, Status status, List<CourseSection> sections,
                          CourseDuration duration, List<Integer> readSections, CourseReviews.Review review) {
        this(id, stepId, stepTitle, order, title, summary, durationMinutes, status, sections, duration, readSections,
                review, null);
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
                duration, read, review, lastSection, lastSectionScroll);
    }

    public CourseResponse withReview(CourseReviews.Review value) {
        return new CourseResponse(id, stepId, stepTitle, order, title, summary, durationMinutes, status, sections,
                duration, readSections, value, lastSection, lastSectionScroll);
    }

    /** Position de lecture : retenue seulement si la section existe encore dans le cours. */
    public CourseResponse withLastSection(Integer section) {
        return withPosition(section, null);
    }

    /** Position de lecture lue (vide = aucune). */
    public CourseResponse withPosition(java.util.Optional<LearnerCoursePositions.Position> position) {
        return position.map(p -> withPosition(p.section(), p.scrollPercent())).orElseGet(() -> withPosition(null, null));
    }

    /** Position de lecture (section + défilement, story #110) : retenue seulement si la section existe encore. */
    public CourseResponse withPosition(Integer section, Integer scrollPercent) {
        Integer kept = section != null && sections.stream().anyMatch(s -> s.order() == section) ? section : null;
        return new CourseResponse(id, stepId, stepTitle, order, title, summary, durationMinutes, status, sections,
                duration, readSections, review, kept, kept == null ? null : scrollPercent);
    }

    public CourseResponse(String id, String stepId, String stepTitle, int order, String title, String summary,
                          int durationMinutes, Status status, List<CourseSection> sections) {
        this(id, stepId, stepTitle, order, title, summary, durationMinutes, status, sections, null);
    }
}
