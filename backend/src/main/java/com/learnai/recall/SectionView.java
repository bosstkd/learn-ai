package com.learnai.recall;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Story #126 : section affichée EN CE MOMENT par un onglet ({@code viewId}, en-tête {@code X-View-Id}) d'un cours
 * (collection {@code section_recall_views}, {@code _id} {@code userId|courseId|viewId}, remplacé à chaque section
 * affichée, supprimé quand l'onglet quitte le cours, TTL {@code expiresAt}). Sert à refuser le « livre fermé » quand
 * la section est encore ouverte dans un AUTRE onglet au démarrage du rappel.
 */
@Document(collection = SectionView.COLLECTION)
@CompoundIndex(name = "ix_section_recall_views_user_course", def = "{'userId': 1, 'courseId': 1}")
public record SectionView(@Id String id, String userId, String courseId, String viewId, int section,
                          Instant displayedAt,
                          @Indexed(name = "ttl_section_recall_views", expireAfter = "0s") Instant expiresAt) {

    public static final String COLLECTION = "section_recall_views";
    /** Vue sans identifiant (ancien client, appel direct) : comptée comme un AUTRE onglet. */
    public static final String UNKNOWN_VIEW = "unknown";

    public static String key(String userId, String courseId, String viewId) {
        return userId + "|" + courseId + "|" + (viewId == null ? UNKNOWN_VIEW : viewId);
    }
}
