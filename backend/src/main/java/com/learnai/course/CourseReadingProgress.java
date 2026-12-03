package com.learnai.course;

import java.util.List;

/**
 * Lecture d'un cours par l'apprenant : sections lues (numéros, croissants), nombre de sections et
 * {@code allSectionsRead} (l'examen est alors accessible ; vrai aussi pour un cours sans contenu).
 */
public record CourseReadingProgress(String courseId, List<Integer> readSections, int totalSections,
                                    boolean allSectionsRead) {
}
