package com.learnai.auth;

import java.time.Duration;

/**
 * Trop d'échecs de connexion : l'email est bloqué temporairement pour l'adresse IP du client
 * ({@link Scope#ACCOUNT}), ou l'adresse IP elle-même est bloquée, tous comptes confondus ({@link Scope#NETWORK}).
 */
public class AccountLockedException extends RuntimeException {

    public enum Scope { ACCOUNT, NETWORK }

    private final Duration retryAfter;
    private final Scope scope;

    public AccountLockedException(Duration retryAfter) {
        this(retryAfter, Scope.ACCOUNT);
    }

    public AccountLockedException(Duration retryAfter, Scope scope) {
        super(message(retryAfter, scope));
        this.retryAfter = retryAfter;
        this.scope = scope;
    }

    public Duration getRetryAfter() {
        return retryAfter;
    }

    public Scope getScope() {
        return scope;
    }

    static String message(Duration retryAfter) {
        return message(retryAfter, Scope.ACCOUNT);
    }

    static String message(Duration retryAfter, Scope scope) {
        long minutes = Math.max(1, (retryAfter.getSeconds() + 59) / 60);
        String delay = "try again in " + minutes + (minutes == 1 ? " minute." : " minutes.");
        return scope == Scope.NETWORK
                ? "Too many failed login attempts from your network, " + delay
                : "Too many failed login attempts. Your account is locked, " + delay;
    }
}
