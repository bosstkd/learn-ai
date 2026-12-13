package com.learnai.exam;

import java.time.Instant;
import java.util.Map;

/**
 * Correction de la dernière tentative, servie par le serveur (story #113) : même forme que la correction gardée
 * par l'onglet ({@code {exam, answers, result}}) + {@code attemptedAt}. {@code exam.questions} = questions posées
 * encore dans la banque, options dans l'ordre de la banque ; {@code result.validation} toujours {@code null}.
 * Story #157 : {@code questionsSource} = origine des questions ({@code FROZEN} exacte, {@code JOURNAL} approchée par
 * le journal des versions, {@code CURRENT_BANK} banque actuelle).
 */
public record LatestExamCorrection(ExamResponse exam, Map<String, String> answers, ExamResult result,
                                   Instant attemptedAt, ExamAttemptReconstruction.Source questionsSource) {

    /** Correction tirée de la copie figée (story #64). */
    public LatestExamCorrection(ExamResponse exam, Map<String, String> answers, ExamResult result,
                                Instant attemptedAt) {
        this(exam, answers, result, attemptedAt, ExamAttemptReconstruction.Source.FROZEN);
    }
}
