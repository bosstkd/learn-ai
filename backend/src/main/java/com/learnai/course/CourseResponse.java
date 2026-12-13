package com.learnai.course;

import com.learnai.glossary.GlossaryResponse;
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
 * hauteur ; null = haut, ou pas de position) : repli de {@code lastSectionAnchor} (story #112 : bloc du contenu en
 * haut de la fenêtre + décalage dans ce bloc, {@link ReadingAnchor} ; null = aucune), que l'interface restaure en
 * priorité (indépendant de la largeur d'écran ; bloc retrouvé par son empreinte si le contenu a changé).
 * {@code lessonSummary} (story #41) : résumé de la leçon (3 à 5 points essentiels), affiché à la fin du cours avant
 * l'accès à l'examen ; vide si le contenu n'est pas rédigé.
 * {@code glossary} (story #60) : termes du glossaire employés dans le texte servi (sections, points clés, résumé),
 * avec leur définition ANGLAISE et leur équivalent français ; l'interface les met en évidence (infobulle).
 */
public record CourseResponse(String id, String stepId, String stepTitle, int order, String title, String summary,
                             int durationMinutes, Status status, List<CourseSection> sections,
                             CourseDuration duration, List<Integer> readSections, CourseReviews.Review review,
                             Integer lastSection, Integer lastSectionScroll, ReadingAnchor lastSectionAnchor,
                             List<String> lessonSummary, List<GlossaryResponse.Term> glossary) {

    public CourseResponse {
        glossary = glossary == null ? List.of() : List.copyOf(glossary);
        lessonSummary = lessonSummary == null ? List.of() : List.copyOf(lessonSummary);
        lastSectionScroll = lastSection == null ? null : lastSectionScroll;
        lastSectionAnchor = lastSection == null ? null : lastSectionAnchor;
        duration = duration == null ? CourseDuration.content(durationMinutes, 0) : duration;
        readSections = readSections == null ? List.of() : List.copyOf(readSections);
        review = review == null ? CourseReviews.Review.NONE : review;
    }

    /** Story #60 : sans termes du glossaire (16 args). */
    public CourseResponse(String id, String stepId, String stepTitle, int order, String title, String summary,
                          int durationMinutes, Status status, List<CourseSection> sections,
                          CourseDuration duration, List<Integer> readSections, CourseReviews.Review review,
                          Integer lastSection, Integer lastSectionScroll, ReadingAnchor lastSectionAnchor,
                          List<String> lessonSummary) {
        this(id, stepId, stepTitle, order, title, summary, durationMinutes, status, sections, duration, readSections,
                review, lastSection, lastSectionScroll, lastSectionAnchor, lessonSummary, null);
    }

    public CourseResponse(String id, String stepId, String stepTitle, int order, String title, String summary,
                          int durationMinutes, Status status, List<CourseSection> sections,
                          CourseDuration duration, List<Integer> readSections, CourseReviews.Review review,
                          Integer lastSection, Integer lastSectionScroll, ReadingAnchor lastSectionAnchor) {
        this(id, stepId, stepTitle, order, title, summary, durationMinutes, status, sections, duration, readSections,
                review, lastSection, lastSectionScroll, lastSectionAnchor, null);
    }

    public CourseResponse(String id, String stepId, String stepTitle, int order, String title, String summary,
                          int durationMinutes, Status status, List<CourseSection> sections,
                          CourseDuration duration, List<Integer> readSections, CourseReviews.Review review,
                          Integer lastSection, Integer lastSectionScroll) {
        this(id, stepId, stepTitle, order, title, summary, durationMinutes, status, sections, duration, readSections,
                review, lastSection, lastSectionScroll, null);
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
                duration, read, review, lastSection, lastSectionScroll, lastSectionAnchor, lessonSummary, glossary);
    }

    public CourseResponse withReview(CourseReviews.Review value) {
        return new CourseResponse(id, stepId, stepTitle, order, title, summary, durationMinutes, status, sections,
                duration, readSections, value, lastSection, lastSectionScroll, lastSectionAnchor, lessonSummary, glossary);
    }

    /** Story #60 : termes du glossaire présents dans le cours (définition anglaise), mis en évidence par l'interface. */
    public CourseResponse withGlossary(List<GlossaryResponse.Term> terms) {
        return new CourseResponse(id, stepId, stepTitle, order, title, summary, durationMinutes, status, sections,
                duration, readSections, review, lastSection, lastSectionScroll, lastSectionAnchor, lessonSummary, terms);
    }

    /** Résumé de la leçon (story #41). */
    public CourseResponse withLessonSummary(List<String> points) {
        return new CourseResponse(id, stepId, stepTitle, order, title, summary, durationMinutes, status, sections,
                duration, readSections, review, lastSection, lastSectionScroll, lastSectionAnchor, points, glossary);
    }

    /** Position de lecture : retenue seulement si la section existe encore dans le cours. */
    public CourseResponse withLastSection(Integer section) {
        return withPosition(section, null, null);
    }

    /** Position de lecture lue (vide = aucune). */
    public CourseResponse withPosition(java.util.Optional<LearnerCoursePositions.Position> position) {
        return position.map(p -> withPosition(p.section(), p.scrollPercent(), p.anchor()))
                .orElseGet(() -> withPosition(null, null, null));
    }

    /** Position de lecture (section + défilement, story #110) : retenue seulement si la section existe encore. */
    public CourseResponse withPosition(Integer section, Integer scrollPercent) {
        return withPosition(section, scrollPercent, null);
    }

    /** Position de lecture avec l'ancre (story #112) : section, défilement et ancre perdus ensemble. */
    public CourseResponse withPosition(Integer section, Integer scrollPercent, ReadingAnchor anchor) {
        Integer kept = section != null && sections.stream().anyMatch(s -> s.order() == section) ? section : null;
        return new CourseResponse(id, stepId, stepTitle, order, title, summary, durationMinutes, status, sections,
                duration, readSections, review, kept, kept == null ? null : scrollPercent, anchor, lessonSummary, glossary);
    }

    public CourseResponse(String id, String stepId, String stepTitle, int order, String title, String summary,
                          int durationMinutes, Status status, List<CourseSection> sections) {
        this(id, stepId, stepTitle, order, title, summary, durationMinutes, status, sections, null);
    }
}
