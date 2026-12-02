package com.learnai.placement;

/** Maîtrise d'un thème déduite du score obtenu à ses questions. */
public enum Mastery {
    /** Score inférieur au seuil : rien n'est validé. */
    NONE,
    /**
     * Ancien résultat (questionnaire sans seuil de score) : n'est plus attribué, conservé pour relire les
     * résultats enregistrés auparavant.
     */
    @Deprecated
    PARTIAL,
    /** Score ≥ {@link PlacementRules#MASTERY_THRESHOLD_PERCENT} % : tous les cours de l'étape sont validés. */
    MASTERED
}
