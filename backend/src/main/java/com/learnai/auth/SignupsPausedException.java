package com.learnai.auth;

import java.time.Duration;

/** Inscriptions suspendues : trop de comptes en attente de confirmation (503 + Retry-After, story #96). */
public class SignupsPausedException extends RuntimeException {

    private final Duration retryAfter;

    public SignupsPausedException(Duration retryAfter) {
        super("New sign-ups are temporarily paused. Please try again later.");
        this.retryAfter = retryAfter;
    }

    public Duration getRetryAfter() {
        return retryAfter;
    }
}
