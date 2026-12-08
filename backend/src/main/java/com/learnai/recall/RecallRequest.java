package com.learnai.recall;

/** Réponse envoyée : question posée et identifiant d'option (choix, vrai/faux) ou texte (réponse courte). */
public record RecallRequest(String questionId, String answer) {
}
