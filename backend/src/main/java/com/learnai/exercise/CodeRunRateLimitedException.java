package com.learnai.exercise;

import com.learnai.error.CodedException;
import com.learnai.error.ErrorCode;
import java.time.Duration;
import java.util.Map;

/** Story #250 : 429 + Retry-After, trop d'exécutions dans la fenêtre ({@code seconds} = attente avant la suivante). */
public class CodeRunRateLimitedException extends CodedException {

    private final transient Duration retryAfter;

    public CodeRunRateLimitedException(Duration retryAfter) {
        super(ErrorCode.CODE_RUN_RATE_LIMITED, Map.of("seconds", seconds(retryAfter)));
        this.retryAfter = retryAfter;
    }

    public Duration getRetryAfter() {
        return retryAfter;
    }

    /** Secondes d'attente arrondies au-dessus, au moins 1. */
    static long seconds(Duration retryAfter) {
        long millis = Math.max(0, retryAfter.toMillis());
        return Math.max(1, (millis + 999) / 1000);
    }
}
