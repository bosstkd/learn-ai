package com.learnai.auth;

import java.time.Duration;

/** Trop d'échecs de connexion consécutifs : le compte (l'email) est bloqué temporairement. */
public class AccountLockedException extends RuntimeException {

    private final Duration retryAfter;

    public AccountLockedException(Duration retryAfter) {
        super(message(retryAfter));
        this.retryAfter = retryAfter;
    }

    public Duration getRetryAfter() {
        return retryAfter;
    }

    static String message(Duration retryAfter) {
        long minutes = Math.max(1, (retryAfter.getSeconds() + 59) / 60);
        return "Too many failed login attempts. Your account is locked, try again in "
                + minutes + (minutes == 1 ? " minute." : " minutes.");
    }
}
