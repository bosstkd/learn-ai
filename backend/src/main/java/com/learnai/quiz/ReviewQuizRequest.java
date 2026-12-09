package com.learnai.quiz;

/**
 * Réponse à UNE question du quiz mixte : {@code questionId} = {@code courseId:questionId}, {@code answer}.
 * {@code reread} = true : correction RELUE dans une autre langue (même réponse) : rien écrit.
 */
public record ReviewQuizRequest(String questionId, String answer, Boolean reread) {

    public ReviewQuizRequest(String questionId, String answer) {
        this(questionId, answer, null);
    }

    boolean isReread() {
        return Boolean.TRUE.equals(reread);
    }
}
