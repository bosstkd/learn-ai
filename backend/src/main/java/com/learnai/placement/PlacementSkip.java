package com.learnai.placement;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Choix d'un apprenant d'ignorer le questionnaire de positionnement d'une roadmap (un document par apprenant et
 * par roadmap, {@code key} = {@link PlacementResult#key(String, String)} ; une seule
 * écriture, idempotente : ignorer de nouveau remplace la date). N'a aucun effet sur la progression : il ne sert
 * qu'à ne plus afficher l'invitation sur la roadmap. Un résultat de positionnement passé ensuite est prioritaire.
 */
@Document(collection = "placement_skips")
public record PlacementSkip(@Id String key, Instant skippedAt) {
}
