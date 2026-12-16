package com.learnai.exercise;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Story #250 : compteur d'exécutions d'un apprenant ({@code _id} = id utilisateur) sur une fenêtre FIXE qui finit à
 * {@code expiresAt} (index TTL ; nettoyage aussi fait à la lecture), voir {@link CodeRunRateLimiter}.
 */
@Document(collection = "code_run_attempts")
public class CodeRunAttempt {

    @Id
    private String id;

    private int count;

    @Indexed(name = "ttl_code_run_attempts", expireAfter = "0s")
    private Instant expiresAt;

    protected CodeRunAttempt() {
    }

    public CodeRunAttempt(String id, int count, Instant expiresAt) {
        this.id = id;
        this.count = count;
        this.expiresAt = expiresAt;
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
