package com.learnai.exam;

import java.time.Instant;
import java.util.Map;

/**
 * Correction de la dernière tentative, servie par le serveur (story #113) : même forme que la correction gardée
 * par l'onglet ({@code {exam, answers, result}}) + {@code attemptedAt}. {@code exam.questions} = questions posées
 * encore dans la banque, options dans l'ordre de la banque ; {@code result.validation} toujours {@code null}.
 */
public record LatestExamCorrection(ExamResponse exam, Map<String, String> answers, ExamResult result,
                                   Instant attemptedAt) {
}
