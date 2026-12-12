package com.learnai.activity;

/**
 * Action d'apprentissage notée dans le jour de l'apprenant (story #29). Story #62 : seules les actions de
 * {@link LearningStreak#STREAK_KINDS} (réviser ou terminer une section) font avancer la série.
 */
public enum ActivityKind {
    /** Section affichée (même déjà lue) : ne compte PAS pour la série (story #62). */
    SECTION_READ,
    EXAM_ATTEMPT,
    FLASHCARD_REVIEW,
    RECALL_ANSWER,
    RECALL_SKIP,
    /** Story #140 : réponse au quiz de révision mixte. */
    REVIEW_QUIZ_ANSWER,
    /** Story #62 : section lue pour la PREMIÈRE fois (entrée dans {@code course_section_reads}) = section terminée. */
    SECTION_COMPLETED
}
