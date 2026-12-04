package com.learnai.exam;

/**
 * L'envoi ne correspond pas au dernier tirage de l'examen (examen rechargé dans un autre onglet, déjà corrigé ou
 * jamais chargé) : 409, l'interface recharge l'examen.
 */
public class StaleExamException extends RuntimeException {

    public StaleExamException() {
        super("This exam is no longer current, please reload it.");
    }
}
