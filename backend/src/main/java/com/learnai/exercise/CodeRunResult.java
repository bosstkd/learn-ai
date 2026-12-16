package com.learnai.exercise;

import java.util.List;

/**
 * Résultat d'une exécution (story #61) : {@code passed}/{@code total} tests, détail par test (nom, réussi, message
 * d'échec), {@code status} OK|TIMEOUT|ERROR, erreur du code (syntaxe...), sortie de ses print() (tronquée), durée, et
 * meilleur score de l'apprenant après cette exécution.
 */
public record CodeRunResult(CodeRunner.Status status, int passed, int total, boolean allPassed,
                            List<CodeRunner.TestOutcome> tests, String error, String output, boolean outputTruncated,
                            long durationMs, int timeoutSeconds, CodeExerciseView.Score best, String code,
                            java.util.Map<String, Object> params, String engine) {

    /**
     * Story #254 : sans code d'issue ({@code code} = CODE_RUN_SYNTAX_ERROR|RUNTIME_ERROR|TIMEOUT|MEMORY_LIMIT|
     * OUTPUT_TRUNCATED traduit par le front, {@code params}), ni moteur ({@code engine} runner-service|sandbox).
     */
    public CodeRunResult(CodeRunner.Status status, int passed, int total, boolean allPassed,
                         List<CodeRunner.TestOutcome> tests, String error, String output, boolean outputTruncated,
                         long durationMs, int timeoutSeconds, CodeExerciseView.Score best) {
        this(status, passed, total, allPassed, tests, error, output, outputTruncated, durationMs, timeoutSeconds, best,
                null, java.util.Map.of(), null);
    }
}
