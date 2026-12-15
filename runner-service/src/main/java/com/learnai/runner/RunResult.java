package com.learnai.runner;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Résultat d'une exécution. exitCode null : pas de fin normale (délai, service occupé ou indisponible). */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record RunResult(RunStatus status, Integer exitCode, String stdout, String stderr, boolean stdoutTruncated,
                        boolean stderrTruncated, long durationMs, String message) {

    public static RunResult busy(long waitedMs) {
        return new RunResult(RunStatus.RUNNER_BUSY, null, "", "", false, false, waitedMs,
                "Too many runs at the same time, please retry in a few seconds.");
    }

    public static RunResult unavailable(String message) {
        return new RunResult(RunStatus.RUNNER_UNAVAILABLE, null, "", "", false, false, 0, message);
    }
}
