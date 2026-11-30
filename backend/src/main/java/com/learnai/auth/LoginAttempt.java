package com.learnai.auth;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Échecs de connexion consécutifs pour un email normalisé (compte existant ou non, pour ne pas
 * révéler l'existence d'un compte). Supprimé après une connexion réussie.
 */
@Document(collection = "login_attempts")
public class LoginAttempt {

    /** Email normalisé. */
    @Id
    private String id;

    /** Échecs consécutifs depuis la dernière réussite ou le dernier blocage. */
    private int failures;

    /** Fin du blocage en cours (null si jamais bloqué). */
    private Instant lockedUntil;

    /** Nettoyage automatique (index TTL) des compteurs inactifs. */
    @Indexed(name = "ttl_login_attempts", expireAfter = "0s")
    private Instant expiresAt;

    protected LoginAttempt() {
    }

    public LoginAttempt(String id, int failures, Instant lockedUntil, Instant expiresAt) {
        this.id = id;
        this.failures = failures;
        this.lockedUntil = lockedUntil;
        this.expiresAt = expiresAt;
    }

    public String getId() {
        return id;
    }

    public int getFailures() {
        return failures;
    }

    public Instant getLockedUntil() {
        return lockedUntil;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }
}
