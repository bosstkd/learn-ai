package com.learnai.exercise;

import com.learnai.error.CodedException;
import com.learnai.error.ErrorCode;
import java.time.Duration;

/** 503 + Retry-After : bac à sable arrêté, sans réponse ({@code CODE_SANDBOX_UNAVAILABLE}) ou saturé ({@code _BUSY}). */
public class CodeSandboxUnavailableException extends CodedException {

    private final transient Duration retryAfter;

    private CodeSandboxUnavailableException(ErrorCode code, Duration retryAfter) {
        super(code);
        this.retryAfter = retryAfter;
    }

    public static CodeSandboxUnavailableException unavailable() {
        return new CodeSandboxUnavailableException(ErrorCode.CODE_SANDBOX_UNAVAILABLE, Duration.ofSeconds(30));
    }

    public static CodeSandboxUnavailableException busy() {
        return new CodeSandboxUnavailableException(ErrorCode.CODE_SANDBOX_BUSY, Duration.ofSeconds(5));
    }

    public Duration getRetryAfter() {
        return retryAfter;
    }
}
