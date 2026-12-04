package com.learnai.course;

import com.learnai.roadmap.Status;
import java.util.List;

/**
 * Récapitulatif d'un cours ({@code GET /api/courses/{id}/takeaways}, story #94) : mêmes métadonnées que
 * {@link CourseResponse} mais, pour chaque section, seulement son numéro, son titre et ses points clés (le
 * Markdown des sections n'est ni lu ni envoyé). {@code sections} : TOUTES les sections du cours (liste de points
 * vide pour une section sans encadré), pour que l'interface compte les sections lues ; {@code readSections} :
 * numéros des sections lues (l'examen exige de toutes les avoir lues, sauf cours validé).
 */
public record CourseTakeaways(String id, String stepId, String stepTitle, int order, String title, Status status,
                              List<SectionTakeaways> sections, List<Integer> readSections) {

    public CourseTakeaways {
        sections = sections == null ? List.of() : List.copyOf(sections);
        readSections = readSections == null ? List.of() : List.copyOf(readSections);
    }

    /** Points clés d'une section. */
    public record SectionTakeaways(int order, String title, List<String> keyTakeaways) {

        public SectionTakeaways {
            keyTakeaways = keyTakeaways == null ? List.of() : List.copyOf(keyTakeaways);
        }
    }
}
