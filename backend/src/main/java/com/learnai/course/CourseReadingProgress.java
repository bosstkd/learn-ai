package com.learnai.course;

import java.util.List;

/**
 * Lecture d'un cours par l'apprenant : sections lues (numéros, croissants), nombre de sections et
 * {@code allSectionsRead} (l'examen est alors accessible ; vrai aussi pour un cours sans contenu). Story #62 :
 * {@code newlyRead} = la section marquée vient d'entrer dans la liste (1re lecture).
 * Story #156 : {@code newlyCompleted} = la fin de la section vient d'être vue pour la première fois (section
 * TERMINÉE pour la série).
 */
public record CourseReadingProgress(String courseId, List<Integer> readSections, int totalSections,
                                    boolean allSectionsRead, boolean newlyRead, boolean newlyCompleted) {

    /** Sans indication de première lecture. */
    public CourseReadingProgress(String courseId, List<Integer> readSections, int totalSections,
                                 boolean allSectionsRead) {
        this(courseId, readSections, totalSections, allSectionsRead, false, false);
    }

    /** Story #62 : même lecture, {@code newlyRead} = la section vient d'être lue pour la PREMIÈRE fois. */
    public CourseReadingProgress withNewlyRead(boolean newly) {
        return new CourseReadingProgress(courseId, readSections, totalSections, allSectionsRead, newly,
                newlyCompleted);
    }

    /** Story #156 : même lecture, {@code newlyCompleted} = la FIN de la section vient d'être vue pour la 1re fois. */
    public CourseReadingProgress withNewlyCompleted(boolean completed) {
        return new CourseReadingProgress(courseId, readSections, totalSections, allSectionsRead, newlyRead,
                completed);
    }
}
