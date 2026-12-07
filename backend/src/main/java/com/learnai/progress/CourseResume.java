package com.learnai.progress;

import com.learnai.course.ReadingAnchor;
import com.learnai.roadmap.Status;
import java.util.List;

/**
 * Réponse de {@code PUT /api/progress/{courseId}} : statut du cours sur la roadmap après l'appel, {@code started}
 * = cet appel a commencé le cours (la roadmap est à recharger), dernière section ouverte et sections lues
 * (numéros croissants), nombre de sections, {@code allSectionsRead} (l'examen est alors accessible),
 * {@code lastSectionScroll} (story #110) : défilement enregistré dans la section (0..100, null = haut) ;
 * {@code lastSectionAnchor} (story #112) : ancre de lecture enregistrée (null = aucune).
 */
public record CourseResume(String courseId, Status status, boolean started, int lastSection,
                           List<Integer> readSections, int totalSections, boolean allSectionsRead,
                           Integer lastSectionScroll, ReadingAnchor lastSectionAnchor) {

    public CourseResume(String courseId, Status status, boolean started, int lastSection,
                        List<Integer> readSections, int totalSections, boolean allSectionsRead,
                        Integer lastSectionScroll) {
        this(courseId, status, started, lastSection, readSections, totalSections, allSectionsRead, lastSectionScroll,
                null);
    }

    public CourseResume(String courseId, Status status, boolean started, int lastSection,
                        List<Integer> readSections, int totalSections, boolean allSectionsRead) {
        this(courseId, status, started, lastSection, readSections, totalSections, allSectionsRead, null);
    }
}
