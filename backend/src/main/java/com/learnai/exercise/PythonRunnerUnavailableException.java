package com.learnai.exercise;

import com.learnai.error.CodedException;
import com.learnai.error.ErrorCode;
import java.time.Duration;

/** Story #250 : 503 + Retry-After, service d'exécution occupé ({@code CODE_RUNNER_BUSY}) ou arrêté ({@code _UNAVAILABLE}). */
public class PythonRunnerUnavailableException extends CodedException {

    private final transient Duration retryAfter;

    private PythonRunnerUnavailableException(ErrorCode code, Duration retryAfter) {
        super(code);
        this.retryAfter = retryAfter;
    }

    public static PythonRunnerUnavailableException busy() {
        return new PythonRunnerUnavailableException(ErrorCode.CODE_RUNNER_BUSY, Duration.ofSeconds(2));
    }

    public static PythonRunnerUnavailableException unavailable() {
        return new PythonRunnerUnavailableException(ErrorCode.CODE_RUNNER_UNAVAILABLE, Duration.ofSeconds(30));
    }

    public Duration getRetryAfter() {
        return retryAfter;
    }
}
