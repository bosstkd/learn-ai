package com.learnai.exam;

import com.learnai.progress.CourseValidation;
import java.util.List;

/**
 * Correction d'un examen. {@code validation} : cours validé et modules débloqués si l'examen est réussi,
 * {@code null} sinon. {@code corrections} : bonne réponse et explication de chaque question (rappel actif).
 * {@code history} : historique des tentatives, cette tentative comprise, et prochaine révision ({@code null}
 * pour une correction pure, non enregistrée).
 */
public record ExamResult(String courseId, int correct, int total, int scorePercent, int passThresholdPercent,
                         boolean passed, List<Correction> corrections, CourseValidation validation,
                         ExamHistory history) {

    public ExamResult(String courseId, int correct, int total, int scorePercent, int passThresholdPercent,
                      boolean passed, List<Correction> corrections, CourseValidation validation) {
        this(courseId, correct, total, scorePercent, passThresholdPercent, passed, corrections, validation, null);
    }

    /**
     * Correction d'une question : {@code answer} = réponse donnée (identifiant d'option ou texte tapé) ;
     * {@code correctOptionId} pour un choix ({@code null} sinon) ; {@code expectedAnswer} = réponse attendue d'une
     * question à réponse courte ({@code null} pour un choix).
     */
    public record Correction(String questionId, String answer, String correctOptionId, boolean correct,
                             String explanation, String expectedAnswer) {

        public Correction(String questionId, String answer, String correctOptionId, boolean correct,
                          String explanation) {
            this(questionId, answer, correctOptionId, correct, explanation, null);
        }
    }
}
