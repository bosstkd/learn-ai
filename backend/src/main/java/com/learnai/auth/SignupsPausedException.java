package com.learnai.auth;

import com.learnai.error.CodedException;
import com.learnai.error.ErrorCode;
import java.time.Duration;

/** Inscriptions suspendues : trop de comptes en attente de confirmation (503 + Retry-After, story #96). */
public class SignupsPausedException extends CodedException {

    private final Duration retryAfter;

    public SignupsPausedException(Duration retryAfter) {
        super(ErrorCode.AUTH_SIGNUPS_PAUSED);
        this.retryAfter = retryAfter;
    }

    public Duration getRetryAfter() {
        return retryAfter;
    }
}
