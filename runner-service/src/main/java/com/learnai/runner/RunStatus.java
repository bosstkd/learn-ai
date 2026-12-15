package com.learnai.runner;

/**
 * Codes STABLES d'une exécution (story #248 ; ne jamais renommer : contrat avec les clients du service).
 * RUNNER_UNAVAILABLE : moteur Docker / proxy injoignable (rien exécuté).
 */
public enum RunStatus {
    OK, SYNTAX_ERROR, RUNTIME_ERROR, TIMEOUT, MEMORY_LIMIT, OUTPUT_TRUNCATED, RUNNER_BUSY, RUNNER_UNAVAILABLE;

    /** Codes de sortie de l'image learnai-python-runner (python-runner/run.py). */
    public static final int EXIT_OK = 0;
    public static final int EXIT_SYNTAX_ERROR = 3;
    public static final int EXIT_MEMORY_ERROR = 4;
    /** 128 + SIGKILL : processus principal tué par le noyau (limite mémoire du conteneur atteinte). */
    public static final int EXIT_KILLED = 137;

    /**
     * Issue d'une exécution (pur). Priorité : délai dépassé, puis mémoire, puis sortie tronquée, puis code de sortie.
     * Le service ne tue lui-même le conteneur qu'au délai : un SIGKILL sans délai dépassé vient du noyau (mémoire).
     */
    public static RunStatus classify(boolean timedOut, int exitCode, boolean outputTruncated) {
        if (timedOut) {
            return TIMEOUT;
        }
        if (exitCode == EXIT_KILLED || exitCode == EXIT_MEMORY_ERROR) {
            return MEMORY_LIMIT;
        }
        if (outputTruncated) {
            return OUTPUT_TRUNCATED;
        }
        if (exitCode == EXIT_OK) {
            return OK;
        }
        return exitCode == EXIT_SYNTAX_ERROR ? SYNTAX_ERROR : RUNTIME_ERROR;
    }
}
