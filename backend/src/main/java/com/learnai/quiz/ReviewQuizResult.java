package com.learnai.quiz;

/**
 * Story #140 : correction d'une question du quiz mixte ({@code expectedAnswer} = id de la bonne option ou 1re réponse
 * acceptée, {@code expectedLabel}/{@code explanation} dans la langue de la requête, {@code section} = n° de la section
 * du cours à relire, null si inconnue).
 */
public record ReviewQuizResult(String id, String courseId, String questionId, String givenAnswer, boolean correct,
                               String expectedAnswer, String expectedLabel, String explanation, Integer section) {
}
