package com.learnai.exam;

/** Élément de relecture inconnu (ou déjà confirmé dans le registre) : 404. */
public class ExpertItemNotFoundException extends RuntimeException {

    public ExpertItemNotFoundException() {
        super("Review item not found.");
    }
}
