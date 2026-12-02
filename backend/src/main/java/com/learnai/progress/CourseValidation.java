package com.learnai.progress;

import java.util.List;

/**
 * Résultat de la validation d'un cours par examen.
 * {@code stepValidated} : le module (étape) du cours est désormais entièrement validé ;
 * {@code unlockedSteps} : modules débloqués par cette validation (vide si aucun), dans l'ordre du parcours.
 */
public record CourseValidation(String courseId, String stepId, boolean stepValidated,
                               List<UnlockedStep> unlockedSteps) {

    public record UnlockedStep(String id, String title) {
    }
}
