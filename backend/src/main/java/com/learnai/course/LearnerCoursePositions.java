package com.learnai.course;

import java.util.Optional;
import java.util.OptionalInt;

/**
 * Position de lecture d'un apprenant dans un cours (story #55) : dernière section ouverte, enregistrée par
 * {@code PUT /api/progress/{courseId}} ; story #110 : et défilement DANS cette section. Interface du package
 * {@code course}, implémentée par {@code progress} (sens des dépendances : progress -> course).
 */
public interface LearnerCoursePositions {

    /**
     * Position : section ({@link CourseSection#order()}) et défilement dans la section ({@code scrollPercent}
     * 0..100 de sa hauteur, null = haut de la section) ; story #112 : ancre de lecture ({@link ReadingAnchor},
     * null = aucune, l'interface se rabat alors sur le pourcentage).
     */
    record Position(int section, Integer scrollPercent, ReadingAnchor anchor) {

        public Position(int section, Integer scrollPercent) {
            this(section, scrollPercent, null);
        }
    }

    /** Dernière position enregistrée, vide si l'apprenant n'a rien ouvert. */
    Optional<Position> position(String userId, String courseId);

    /** Dernière section ouverte, vide si l'apprenant n'a rien ouvert. */
    default OptionalInt lastSection(String userId, String courseId) {
        return position(userId, courseId).map(p -> OptionalInt.of(p.section())).orElse(OptionalInt.empty());
    }

    /** Aucune position (tests unitaires). */
    LearnerCoursePositions NONE = (userId, courseId) -> Optional.empty();
}
