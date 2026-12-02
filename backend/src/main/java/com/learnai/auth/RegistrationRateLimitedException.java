package com.learnai.auth;

import java.time.Duration;

/** Trop d'inscriptions ou de renvois de lien demandés depuis la même adresse IP : 429 avec {@code Retry-After}. */
public class RegistrationRateLimitedException extends RuntimeException {

    private final Duration retryAfter;

    public RegistrationRateLimitedException(Duration retryAfter) {
        super(message(retryAfter));
        this.retryAfter = retryAfter;
    }

    public Duration getRetryAfter() {
        return retryAfter;
    }

    static String message(Duration retryAfter) {
        long minutes = Math.max(1, (retryAfter.getSeconds() + 59) / 60);
        return "Too many sign-up or email requests from your network. Please try again in "
                + minutes + (minutes == 1 ? " minute." : " minutes.");
    }
}
