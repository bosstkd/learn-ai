package com.learnai.exercise;

/**
 * Story #250 : réponse BRUTE du service d'exécution Python (runner-service, {@code POST /api/runs}) : statut stable
 * ({@code OK, SYNTAX_ERROR, RUNTIME_ERROR, TIMEOUT, MEMORY_LIMIT, OUTPUT_TRUNCATED, RUNNER_BUSY, RUNNER_UNAVAILABLE}),
 * code de sortie (null sans fin normale), sorties standard et d'erreur (déjà tronquées par le service), durée.
 */
public record PythonRunOutcome(String status, Integer exitCode, String stdout, String stderr, boolean stdoutTruncated,
                               boolean stderrTruncated, long durationMs) {

    public static final String OK = "OK";
    public static final String SYNTAX_ERROR = "SYNTAX_ERROR";
    public static final String RUNTIME_ERROR = "RUNTIME_ERROR";
    public static final String TIMEOUT = "TIMEOUT";
    public static final String MEMORY_LIMIT = "MEMORY_LIMIT";
    public static final String OUTPUT_TRUNCATED = "OUTPUT_TRUNCATED";
    public static final String RUNNER_BUSY = "RUNNER_BUSY";
    public static final String RUNNER_UNAVAILABLE = "RUNNER_UNAVAILABLE";

    public PythonRunOutcome {
        status = status == null || status.isBlank() ? RUNNER_UNAVAILABLE : status;
        stdout = stdout == null ? "" : stdout;
        stderr = stderr == null ? "" : stderr;
    }

    /** Service injoignable, arrêté, réponse illisible ou délai client dépassé : rien n'a été exécuté (ou on l'ignore). */
    public static PythonRunOutcome unavailable() {
        return new PythonRunOutcome(RUNNER_UNAVAILABLE, null, "", "", false, false, 0);
    }

    public static PythonRunOutcome busy() {
        return new PythonRunOutcome(RUNNER_BUSY, null, "", "", false, false, 0);
    }
}
