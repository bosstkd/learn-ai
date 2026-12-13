package com.learnai.course;

import java.time.Instant;

/**
 * Story #125 : la section {@code section} du cours vient d'être AFFICHÉE à l'apprenant (signalée par
 * {@code PUT /api/progress/{courseId}}, quel que soit l'onglet). Publié par
 * {@link CourseReadingService#markReadOfAccessibleCourse} ; écouté par le rappel « livre fermé » (package recall).
 * Story #126 : {@code viewId} = onglet qui l'affiche ({@link CourseViews}, null = inconnu).
 */
public record SectionDisplayed(String userId, String courseId, int section, Instant at, String viewId) {

    public SectionDisplayed(String userId, String courseId, int section, Instant at) {
        this(userId, courseId, section, at, null);
    }
}
