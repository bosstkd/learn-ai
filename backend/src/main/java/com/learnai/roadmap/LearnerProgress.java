package com.learnai.roadmap;

import java.util.Map;

/**
 * Progression d'apprentissage d'un apprenant telle que la roadmap en a besoin. Interface définie dans
 * {@code roadmap} et implémentée dans {@code progress} ({@code progress.ProgressRoadmapState}) : le package
 * {@code roadmap} ne dépend pas de {@code progress} (seul {@code progress} dépend de {@code roadmap} ; vérifié par
 * {@code PackageDependenciesTest}).
 */
public interface LearnerProgress {

    /**
     * Statut acquis par l'apprentissage (cours commencé ou validé par examen) de chaque cours touché par
     * l'apprenant, toutes roadmaps confondues : une requête. Cours absent = aucune progression. N'inclut pas les
     * validations par positionnement (déduites de {@link LearnerPlacements}).
     */
    Map<String, ProgressStatus> learningStatuses(String userId);

    /**
     * Statuts ({@link #learningStatuses}) et lecture en cours de chaque cours ({@link CourseActivity}, cours
     * absent = jamais ouvert depuis la story #25), lus ensemble : une requête.
     */
    default Learning learning(String userId) {
        return new Learning(learningStatuses(userId), Map.of());
    }

    record Learning(Map<String, ProgressStatus> statuses, Map<String, CourseActivity> activity) {

        public Learning {
            statuses = Map.copyOf(statuses);
            activity = Map.copyOf(activity);
        }
    }
}
