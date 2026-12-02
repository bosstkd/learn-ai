package com.learnai.auth;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Révocation de sessions, supprimée par l'index TTL de MongoDB quand plus aucun jeton concerné ne peut être valide.
 * <ul>
 *   <li>{@code _id} = {@code sid} : session fermée par une déconnexion ({@code revokedBefore} null).</li>
 *   <li>{@code _id} = {@code user:<userId>} ({@link #forUser}) : déconnexion de tous les appareils ; les sessions de
 *   l'utilisateur ouvertes avant {@code revokedBefore} sont refusées.</li>
 * </ul>
 */
@Document(collection = "revoked_sessions")
public class RevokedSession {

    @Id
    private String id;

    @Indexed(name = "ttl_revoked_sessions", expireAfter = "0s")
    private Instant expiresAt;

    private Instant revokedBefore;

    protected RevokedSession() {
    }

    public RevokedSession(String id, Instant expiresAt) {
        this(id, expiresAt, null);
    }

    public RevokedSession(String id, Instant expiresAt, Instant revokedBefore) {
        this.id = id;
        this.expiresAt = expiresAt;
        this.revokedBefore = revokedBefore;
    }

    /** Identifiant du document de révocation de toutes les sessions d'un utilisateur. */
    public static String forUser(String userId) {
        return "user:" + userId;
    }

    public String getId() {
        return id;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getRevokedBefore() {
        return revokedBefore;
    }
}
