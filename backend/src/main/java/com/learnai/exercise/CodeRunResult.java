package com.learnai.exercise;

import java.util.List;

/**
 * Résultat d'une exécution (story #61) : {@code passed}/{@code total} tests, détail par test (nom, réussi, message
 * d'échec), {@code status} OK|TIMEOUT|ERROR, erreur du code (syntaxe...), sortie de ses print() (tronquée), durée, et
 * meilleur score de l'apprenant après cette exécution.
 */
public record CodeRunResult(CodeRunner.Status status, int passed, int total, boolean allPassed,
                            List<CodeRunner.TestOutcome> tests, String error, String output, boolean outputTruncated,
                            long durationMs, int timeoutSeconds, CodeExerciseView.Score best) {
}
