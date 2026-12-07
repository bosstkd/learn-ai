package com.learnai.exam;

import java.util.Map;

/**
 * Événement Spring (story #112) : un apprenant vient de répondre aux questions {@code answers} (id de question ->
 * réponse juste) d'une tentative d'examen du cours {@code courseId}, enregistrée. Publié par {@link ExamService}
 * APRÈS l'enregistrement de la tentative ; écouté par {@code FlashcardService} : la flashcard de chaque question
 * posée est programmée comme une révision (juste = GOOD, fausse = AGAIN), au lieu de rester une NOUVELLE carte qui
 * consommerait le plafond quotidien. {@code timeZone} : en-tête {@code X-Time-Zone} déjà validé (null = inconnu).
 */
public record ExamAnswered(String userId, String courseId, Map<String, Boolean> answers, String timeZone) {

    public ExamAnswered {
        answers = Map.copyOf(answers);
    }
}
