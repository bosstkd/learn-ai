package com.learnai.auth;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

/** Inscriptions tentées depuis une adresse IP pendant la fenêtre en cours (fenêtre fixe). */
@Document(collection = "registration_attempts")
public class RegistrationAttempt {

    /** Adresse IP cliente. */
    @Id
    private String id;

    /** Tentatives depuis le début de la fenêtre. */
    private int count;

    /** Fin de la fenêtre ; le document est ensuite supprimé par l'index TTL. */
    @Indexed(name = "ttl_registration_attempts", expireAfter = "0s")
    private Instant expiresAt;

    protected RegistrationAttempt() {
    }

    public String getId() {
        return id;
    }

    public int getCount() {
        return count;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }
}
