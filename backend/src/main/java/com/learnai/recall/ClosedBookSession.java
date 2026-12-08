package com.learnai.recall;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Story #125 : rappel « livre fermé » démarré par l'apprenant sur une section (collection
 * {@code section_recall_closed_book}, {@code _id} {@code userId|courseId|section}, remplacé à chaque démarrage).
 * {@code exposedAt} : première fois que la section a été AFFICHÉE depuis le démarrage (autre onglet, retour à la
 * section) ; null = restée masquée. Supprimé automatiquement après {@code expiresAt} (TTL).
 */
@Document(collection = ClosedBookSession.COLLECTION)
public record ClosedBookSession(@Id String id, String userId, String courseId, int section, Instant startedAt,
                                Instant exposedAt,
                                @Indexed(name = "ttl_section_recall_closed_book", expireAfter = "0s") Instant expiresAt) {

    public static final String COLLECTION = "section_recall_closed_book";

    public static String key(String userId, String courseId, int section) {
        return userId + "|" + courseId + "|" + section;
    }

    /**
     * Réponse donnée à {@code at} « livre fermé » (pur) : rappel démarré avant, depuis au plus {@code maxAge}, et
     * section jamais réaffichée depuis.
     */
    public static boolean closedBookAt(ClosedBookSession session, Instant at, java.time.Duration maxAge) {
        return session != null && session.exposedAt() == null && !session.startedAt().isAfter(at)
                && !at.isAfter(session.startedAt().plus(maxAge));
    }
}
