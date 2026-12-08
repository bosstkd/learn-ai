package com.learnai.course;

import com.learnai.roadmap.Status;
import java.util.List;

/**
 * Récapitulatif d'un cours ({@code GET /api/courses/{id}/takeaways}, story #94) : mêmes métadonnées que
 * {@link CourseResponse} mais, pour chaque section, seulement son numéro, son titre et ses points clés (le
 * Markdown des sections n'est ni lu ni envoyé). {@code sections} : TOUTES les sections du cours (liste de points
 * vide pour une section sans encadré), pour que l'interface compte les sections lues ; {@code readSections} :
 * numéros des sections lues (l'examen exige de toutes les avoir lues, sauf cours validé) ; {@code lessonSummary}
 * (story #41) : résumé de la leçon (3 à 5 points), consultable depuis la fiche du module de la roadmap.
 */
public record CourseTakeaways(String id, String stepId, String stepTitle, int order, String title, Status status,
                              List<SectionTakeaways> sections, List<Integer> readSections,
                              List<String> lessonSummary) {

    public CourseTakeaways {
        lessonSummary = lessonSummary == null ? List.of() : List.copyOf(lessonSummary);
        sections = sections == null ? List.of() : List.copyOf(sections);
        readSections = readSections == null ? List.of() : List.copyOf(readSections);
    }

    /** Sans résumé de leçon (document antérieur à la story #41). */
    public CourseTakeaways(String id, String stepId, String stepTitle, int order, String title, Status status,
                           List<SectionTakeaways> sections, List<Integer> readSections) {
        this(id, stepId, stepTitle, order, title, status, sections, readSections, null);
    }

    /** Points clés d'une section. */
    public record SectionTakeaways(int order, String title, List<String> keyTakeaways) {

        public SectionTakeaways {
            keyTakeaways = keyTakeaways == null ? List.of() : List.copyOf(keyTakeaways);
        }
    }
}
