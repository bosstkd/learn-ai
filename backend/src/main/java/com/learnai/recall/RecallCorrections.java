package com.learnai.recall;

import java.util.List;

/**
 * Story #139 : textes des corrections des questions de rappel DÉJÀ RÉPONDUES par l'apprenant dans la section, dans la
 * langue de la requête ({@code GET .../recall/corrections?ids=}) : l'interface les remplace en place quand la langue
 * change. Une question jamais répondue n'est pas renvoyée (aucune bonne réponse divulguée) ; rien n'est écrit.
 */
public record RecallCorrections(String courseId, int section, List<Correction> corrections) {

    /** Mêmes champs que la correction de {@link RecallResult} (identifiants inchangés, seuls les textes changent). */
    public record Correction(String questionId, String expectedAnswer, String expectedLabel, String explanation) {
    }
}
