package com.learnai.placement;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Choix d'un apprenant d'ignorer le questionnaire de positionnement (un document par apprenant, une seule
 * écriture, idempotente : ignorer de nouveau remplace la date). N'a aucun effet sur la progression : il ne sert
 * qu'à ne plus afficher l'invitation sur la roadmap. Un résultat de positionnement passé ensuite est prioritaire.
 */
@Document(collection = "placement_skips")
public record PlacementSkip(@Id String userId, Instant skippedAt) {
}
