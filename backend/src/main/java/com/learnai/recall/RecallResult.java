package com.learnai.recall;

import com.learnai.flashcard.FlashcardService;

/**
 * Correction immédiate d'une question de rappel : {@code expectedAnswer} = identifiant de la bonne option ou
 * première réponse acceptée, {@code expectedLabel} = libellé à afficher, {@code explanation} ; {@code review} =
 * effet sur la répétition espacée (flashcard de la même question).
 */
public record RecallResult(String courseId, int section, String questionId, String givenAnswer, boolean correct,
                           String expectedAnswer, String expectedLabel, String explanation,
                           FlashcardService.RecallScheduling review) {
}
