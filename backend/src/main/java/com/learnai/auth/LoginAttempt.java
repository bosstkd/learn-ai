package com.learnai.auth;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Compteur d'échecs de connexion (voir {@link LoginAttemptService}), deux sortes de documents :
 * <ul>
 *   <li>{@code _id} = {@link LoginAttemptService#accountKey} : échecs consécutifs pour un email normalisé (compte
 *   existant ou non, pour ne pas révéler l'existence d'un compte) <b>depuis une adresse IP</b> ; {@code email}
 *   renseigné. Supprimé après une connexion réussie depuis cette adresse.</li>
 *   <li>{@code _id} = {@link LoginAttemptService#ipKey} : échecs de l'adresse IP, tous emails confondus, sur une
 *   fenêtre fixe ({@code email} null).</li>
 * </ul>
 */
@Document(collection = "login_attempts")
public class LoginAttempt {

    @Id
    private String id;

    /** Email normalisé (compteur par compte et par IP), null pour un compteur d'adresse IP. */
    @Indexed(name = "ix_login_attempts_email", sparse = true)
    private String email;

    /** Échecs depuis la dernière réussite, le dernier blocage ou le début de la fenêtre (compteur d'IP). */
    private int failures;

    /** Fin du blocage en cours (null si jamais bloqué). */
    private Instant lockedUntil;

    /** Nettoyage automatique (index TTL) ; pour un compteur d'IP, fin de la fenêtre de comptage. */
    @Indexed(name = "ttl_login_attempts", expireAfter = "0s")
    private Instant expiresAt;

    protected LoginAttempt() {
    }

    public LoginAttempt(String id, String email, int failures, Instant lockedUntil, Instant expiresAt) {
        this.id = id;
        this.email = email;
        this.failures = failures;
        this.lockedUntil = lockedUntil;
        this.expiresAt = expiresAt;
    }

    public String getId() {
        return id;
    }

    public String getEmail() {
        return email;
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
