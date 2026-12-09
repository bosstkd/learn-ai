package com.learnai.quiz;

import java.util.List;

/**
 * Story #140 : textes des questions {@code ids} du quiz mixte dans la langue de la requête (changement de langue en
 * cours de quiz : seuls les textes changent ; ordre des options et réponses gardés par l'interface). Rien écrit.
 */
public record ReviewQuizTexts(String roadmapId, List<ReviewQuiz.QuizQuestion> questions) {
}
