package com.learnai.exercise;

import java.time.Instant;
import java.util.List;

/**
 * Story #251 : réponse de {@code POST /api/exercises/{id}/validate}. {@code status} : PASSED (tous les tests cachés
 * passés), FAILED (au moins un échec d'assertion ou une exception), SYNTAX_ERROR, LOAD_ERROR (exception au chargement
 * du code), TIMEOUT, MEMORY_LIMIT, INTERRUPTED (le programme a arrêté la validation : aucun résultat signé). Chaque
 * test = libellé dans la langue servie (repli anglais, voir {@code localization}) + réussi ou non + type d'erreur
 * GÉNÉRIQUE ({@code ASSERTION, EXCEPTION, TIMEOUT, MEMORY_LIMIT, SYNTAX_ERROR, INTERRUPTED}, null si réussi). Ni code,
 * ni valeur attendue, ni nom technique de test. {@code recorded} = réussite enregistrée PAR CET APPEL ;
 * {@code exercisePassedAt} = date de la réussite enregistrée (null si jamais) ; {@code courseValidated} = le cours a
 * été validé par cet appel ; {@code unlockedSteps} = modules débloqués.
 */
public record ExerciseValidationResult(String exerciseId, String courseId, String status, int passedTests, int total,
                                       List<TestResult> tests, boolean recorded, Instant exercisePassedAt,
                                       boolean courseValidated, List<UnlockedStep> unlockedSteps,
                                       int timeoutSeconds) {

    public record TestResult(int index, String label, boolean passed, String error) {
    }

    public record UnlockedStep(String id, String title) {
    }
}
