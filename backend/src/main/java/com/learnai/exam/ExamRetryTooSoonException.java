package com.learnai.exam;

import com.learnai.error.CodedException;
import com.learnai.error.ErrorCode;
import java.time.Duration;
import java.time.Instant;

/**
 * Examen redemandé (ou envoyé) moins de {@code app.exams.retry-delay} (30 minutes par défaut) après un échec (story #23) :
 * 429 + {@code Retry-After} ; {@code retryAvailableAt} = date à partir de laquelle il peut être repassé.
 */
public class ExamRetryTooSoonException extends CodedException {

    private final Instant retryAvailableAt;
    private final Duration retryAfter;

    public ExamRetryTooSoonException(Instant retryAvailableAt, Instant now) {
        super(ErrorCode.EXAM_ATTEMPT_LOCKED);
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
