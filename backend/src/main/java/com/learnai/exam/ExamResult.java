package com.learnai.exam;

import com.learnai.progress.CourseValidation;
import java.util.List;

/**
 * Correction d'un examen. {@code validation} : cours validé et modules débloqués si l'examen est réussi,
 * {@code null} sinon. {@code corrections} : bonne réponse et explication de chaque question (rappel actif).
 */
public record ExamResult(String courseId, int correct, int total, int scorePercent, int passThresholdPercent,
                         boolean passed, List<Correction> corrections, CourseValidation validation) {

    public record Correction(String questionId, String answer, String correctOptionId, boolean correct,
                             String explanation) {
    }
}
