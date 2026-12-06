package com.learnai.course;

import java.util.OptionalInt;

/**
 * Position de lecture d'un apprenant dans un cours (story #55) : dernière section ouverte, enregistrée par
 * {@code PUT /api/progress/{courseId}}. Interface du package {@code course}, implémentée par {@code progress}
 * (sens des dépendances : progress -> course).
 */
public interface LearnerCoursePositions {

    /** Dernière section ouverte (numéro {@link CourseSection#order()}), vide si l'apprenant n'a rien ouvert. */
    OptionalInt lastSection(String userId, String courseId);

    /** Aucune position (tests unitaires). */
    LearnerCoursePositions NONE = (userId, courseId) -> OptionalInt.empty();
}
