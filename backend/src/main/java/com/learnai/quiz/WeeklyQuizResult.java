package com.learnai.quiz;

/**
 * Story #48 : correction d'une question du quiz hebdomadaire (mêmes champs que le quiz mixte, textes dans la langue
 * de la requête) + {@code completed}/{@code summary} : bilan renseigné dès que la dernière question est répondue.
 */
public record WeeklyQuizResult(String id, String courseId, String questionId, String givenAnswer, boolean correct,
                               String expectedAnswer, String expectedLabel, String explanation, Integer section,
                               boolean completed, WeeklyQuizSummary summary) {
}
