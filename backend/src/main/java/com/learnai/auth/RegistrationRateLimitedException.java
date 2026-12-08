package com.learnai.auth;

import com.learnai.error.CodedException;
import com.learnai.error.ErrorCode;
import com.learnai.error.FieldErrors;
import java.time.Duration;

/** Trop d'inscriptions ou de renvois de lien demandés depuis la même adresse IP : 429 avec {@code Retry-After}. */
public class RegistrationRateLimitedException extends CodedException {

    private final Duration retryAfter;

    public RegistrationRateLimitedException(Duration retryAfter) {
        super(ErrorCode.AUTH_REGISTRATION_RATE_LIMITED, java.util.Map.of("minutes", minutes(retryAfter)),
                FieldErrors.none(), message(retryAfter));
        this.retryAfter = retryAfter;
    }

    public Duration getRetryAfter() {
        return retryAfter;
    }

    static long minutes(Duration retryAfter) {
        return Math.max(1, (retryAfter.getSeconds() + 59) / 60);
    }

    /** Message anglais exact (pluriel) ; le modèle {@link ErrorCode#AUTH_REGISTRATION_RATE_LIMITED} sert au code. */
    static String message(Duration retryAfter) {
        long minutes = minutes(retryAfter);
        return "Too many sign-up or email requests from your network. Please try again in "
                + minutes + (minutes == 1 ? " minute." : " minutes.");
    }
}
