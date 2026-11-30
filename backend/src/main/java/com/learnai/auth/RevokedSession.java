package com.learnai.auth;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Session fermée par une déconnexion. Les jetons portant ce {@code sid} sont refusés jusqu'à leur
 * expiration naturelle ; le document est ensuite supprimé par l'index TTL de MongoDB.
 */
@Document(collection = "revoked_sessions")
public class RevokedSession {

    @Id
    private String id;

    @Indexed(name = "ttl_revoked_sessions", expireAfter = "0s")
    private Instant expiresAt;

    protected RevokedSession() {
    }

    public RevokedSession(String id, Instant expiresAt) {
        this.id = id;
        this.expiresAt = expiresAt;
    }

    public String getId() {
        return id;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }
}
