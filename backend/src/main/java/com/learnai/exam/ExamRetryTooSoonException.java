package com.learnai.exam;

import java.time.Duration;
import java.time.Instant;

/**
 * Examen redemandé (ou envoyé) moins de {@code app.exams.retry-delay} (10 minutes) après un échec (story #23) :
 * 429 + {@code Retry-After} ; {@code retryAvailableAt} = date à partir de laquelle il peut être repassé.
 */
public class ExamRetryTooSoonException extends RuntimeException {

    private final Instant retryAvailableAt;
    private final Duration retryAfter;

    public ExamRetryTooSoonException(Instant retryAvailableAt, Instant now) {
        super("Please wait before retaking this exam: review the course in the meantime.");
        this.retryAvailableAt = retryAvailableAt;
        this.retryAfter = Duration.between(now, retryAvailableAt);
    }

    public Instant getRetryAvailableAt() {
        return retryAvailableAt;
    }

    public Duration getRetryAfter() {
        return retryAfter;
    }
}
