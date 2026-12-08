package com.learnai.flashcard;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Story #126 : séance de révision OUVERTE par le serveur ({@code POST /api/reviews/sessions/start}, collection
 * {@code flashcard_review_session_starts}). {@code startedAt} = heure SERVEUR du premier recto affiché ;
 * {@code ratings} / {@code lastRatingAt} = notes enregistrées par le serveur pour cet apprenant depuis (comptées à
 * chaque révision réussie). Consommée (supprimée) à l'enregistrement de la séance ; sinon effacée par TTL à
 * {@code expiresAt}.
 */
@Document(collection = ReviewSessionStart.COLLECTION)
public record ReviewSessionStart(@Id String id, @Indexed(name = "ix_flashcard_review_session_starts_user") String userId,
                                 String roadmapId, Instant startedAt, int ratings, Instant lastRatingAt,
                                 @Indexed(name = "ttl_flashcard_review_session_starts", expireAfter = "0s")
                                 Instant expiresAt) {

    public static final String COLLECTION = "flashcard_review_session_starts";

    /**
     * Durée MESURÉE PAR LE SERVEUR (pure) : du démarrage à la dernière note enregistrée (0 sans note).
     */
    public long measuredDurationMs() {
        return lastRatingAt == null ? 0 : Math.max(0, lastRatingAt.toEpochMilli() - startedAt.toEpochMilli());
    }
}
