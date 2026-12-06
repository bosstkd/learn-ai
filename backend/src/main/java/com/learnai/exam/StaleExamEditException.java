package com.learnai.exam;

/**
 * Administration de la banque : la question a changé depuis qu'elle a été affichée (autre administrateur, import
 * d'une nouvelle version du fichier) : 409, l'interface la recharge.
 */
public class StaleExamEditException extends RuntimeException {

    public static final String QUESTION = "This question changed meanwhile, please reload it.";
    public static final String ITEM = "This review item changed meanwhile, please reload it.";
    /** Story #30 : banque entière d'un cours. */
    /** Story #111 : banque de rappel modifiée depuis son affichage. */
    public static final String RECALL = "These recall questions changed meanwhile, please reload them.";
    public static final String BANK = "This exam changed meanwhile, please reload it.";
    public static final String CONFLICT = "This merge conflict is no longer current, please reload it.";

    public StaleExamEditException(String message) {
        super(message);
    }
}
