package com.learnai.progress;

/** Origine d'une progression. */
public enum ProgressSource {
    /** Progression acquise en suivant le cours (examen). Valeur par défaut des anciens documents (champ absent). */
    LEARNING,
    /** Cours « validé par positionnement » (questionnaire de niveau) ; remis à zéro à chaque nouveau passage. */
    PLACEMENT
}
