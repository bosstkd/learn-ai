package com.learnai.flashcard;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Story #125 : séance de révision TERMINÉE, mesurée dans le navigateur et enregistrée ({@code POST
 * /api/reviews/sessions}). {@code reviewedCards} = notes données (répétitions du jour comprises) ;
 * {@code durationMs} = du premier recto affiché à la dernière note ; {@code verifiedCards} = cartes dont le serveur a
 * bien enregistré une révision de cet apprenant pendant la séance (0 = séance non prouvée, ignorée par le
 * calibrage).
 */
@Document(collection = ReviewSession.COLLECTION)
@CompoundIndex(name = "ix_flashcard_review_sessions_user_ended", def = "{'userId': 1, 'endedAt': -1}")
public record ReviewSession(@Id String id, String userId, String roadmapId, int reviewedCards, long durationMs,
                            int verifiedCards, Instant startedAt,
                            @Indexed(name = "ix_flashcard_review_sessions_ended") Instant endedAt) {

    public static final String COLLECTION = "flashcard_review_sessions";

    /** Secondes par note donnée. */
    public double secondsPerCard() {
        return reviewedCards <= 0 ? 0 : durationMs / 1000.0 / reviewedCards;
    }
}
