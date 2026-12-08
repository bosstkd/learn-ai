package com.learnai.dashboard;

/**
 * Action proposée par le tableau de bord (story #44).
 * <ul>
 *   <li>{@code REVIEW_FLASHCARDS} : révisions du jour ({@code count} cartes dues) ;</li>
 *   <li>{@code REVIEW_EXAM} : révision espacée d'un examen due ({@code count} examens dus ; {@code courseId} = le
 *   plus anciennement dû) ;</li>
 *   <li>{@code CONTINUE_COURSE} : reprendre la leçon {@code courseId} à la section {@code section} ;</li>
 *   <li>{@code START_COURSE} : commencer la prochaine leçon {@code courseId} ;</li>
 *   <li>{@code ROADMAP_COMPLETED} : tous les cours de la roadmap sont validés ;</li>
 *   <li>{@code OPEN_ROADMAP} : aucune leçon ouvrable (roadmap vide ou bloquée) : ouvrir la roadmap.</li>
 * </ul>
 * Champs inutiles à une action = {@code null} (et {@code count} = 0).
 */
public record DashboardAction(Kind kind, String courseId, String courseTitle, String stepId, Integer section,
                              int count) {

    public enum Kind {
        REVIEW_FLASHCARDS,
        REVIEW_EXAM,
        CONTINUE_COURSE,
        START_COURSE,
        ROADMAP_COMPLETED,
        OPEN_ROADMAP
    }

    static DashboardAction of(Kind kind) {
        return new DashboardAction(kind, null, null, null, null, 0);
    }

}
