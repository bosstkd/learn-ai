package com.learnai.auth;

import com.learnai.error.CodedException;
import com.learnai.error.ErrorCode;
import com.learnai.error.FieldErrors;
import java.time.Duration;

/**
 * Trop d'échecs de connexion : l'email est bloqué temporairement pour l'adresse IP du client
 * ({@link Scope#ACCOUNT}), ou l'adresse IP elle-même est bloquée, tous comptes confondus ({@link Scope#NETWORK}).
 */
public class AccountLockedException extends CodedException {

    public enum Scope {
        /** Email bloqué pour cette adresse IP (ou cet appareil de confiance). */
        ACCOUNT,
        /** Adresse IP bloquée, tous comptes confondus (appareils inconnus). */
        NETWORK,
        /** Compte attaqué depuis de nombreuses adresses : bloqué pour tout appareil inconnu. */
        DISTRIBUTED
    }

    private final Duration retryAfter;
    private final Scope scope;

    public AccountLockedException(Duration retryAfter) {
        this(retryAfter, Scope.ACCOUNT);
    }

    public AccountLockedException(Duration retryAfter, Scope scope) {
        super(codeOf(scope), java.util.Map.of("minutes", minutes(retryAfter)), FieldErrors.none(),
                message(retryAfter, scope));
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

    static long minutes(Duration retryAfter) {
        return Math.max(1, (retryAfter.getSeconds() + 59) / 60);
    }

    static ErrorCode codeOf(Scope scope) {
        return switch (scope) {
            case NETWORK -> ErrorCode.AUTH_NETWORK_LOCKED;
            case DISTRIBUTED -> ErrorCode.AUTH_ACCOUNT_LOCKED_DISTRIBUTED;
            case ACCOUNT -> ErrorCode.AUTH_ACCOUNT_LOCKED;
        };
    }

    /** Message anglais exact (pluriel) ; le code et {@code minutes} servent à la traduction. */
    static String message(Duration retryAfter, Scope scope) {
        long minutes = minutes(retryAfter);
        String delay = "try again in " + minutes + (minutes == 1 ? " minute." : " minutes.");
        return switch (scope) {
            case NETWORK -> "Too many failed login attempts from your network, " + delay;
            case DISTRIBUTED -> "Too many failed login attempts on this account, " + delay
                    + " You can still log in from a device you have already used.";
            case ACCOUNT -> "Too many failed login attempts. Your account is locked, " + delay;
        };
    }
}
