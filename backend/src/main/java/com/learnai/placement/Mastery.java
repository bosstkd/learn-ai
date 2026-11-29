package com.learnai.placement;

/** Maîtrise d'un domaine déduite des réponses au questionnaire. */
public enum Mastery {
    /** Rien n'est validé. */
    NONE,
    /** Les cours d'introduction du domaine ({@code partialCourses}) sont validés. */
    PARTIAL,
    /** Tous les cours de l'étape du domaine sont validés. */
    MASTERED
}
