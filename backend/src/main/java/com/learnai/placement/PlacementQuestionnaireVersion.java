package com.learnai.placement;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Version du questionnaire de positionnement conservée en base (collection {@code placement_questionnaires}) :
 * copie complète du questionnaire tel qu'il était lors des passages qui la référencent. Jamais modifiée ni
 * supprimée : un résultat ancien s'affiche toujours avec les titres de niveau et libellés d'objectif de la
 * version qu'il a passée, même après modification du fichier JSON.
 */
@Document(collection = "placement_questionnaires")
public record PlacementQuestionnaireVersion(@Id String version, PlacementDefinition definition, Instant registeredAt) {
}
