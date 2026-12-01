package com.learnai.progress;

/** Origine d'une progression. */
public enum ProgressSource {
    /** Progression acquise en suivant le cours (examen). Valeur par défaut des anciens documents (champ absent). */
    LEARNING,
    /**
     * Ancien format (avant la story #67) : cours « validé par positionnement » écrit dans {@code course_progress}.
     * N'est plus écrit : la validation par positionnement est déduite de {@code placement_results}.
     */
    PLACEMENT
}
