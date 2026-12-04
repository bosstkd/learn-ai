package com.learnai.placement;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Version du questionnaire de positionnement conservée en base (collection {@code placement_questionnaires}) :
 * copie complète du questionnaire tel qu'il était lors des passages qui la référencent. Son contenu n'est jamais
 * modifié : un résultat ancien s'affiche toujours avec les titres de niveau et libellés d'objectif de la version
 * qu'il a passée, même après modification du fichier JSON.
 * <p>
 * {@code retiredAt} : date à laquelle la version a cessé d'être courante ({@code null} = courante, ou pas
 * encore constaté). Une version retirée depuis plus de {@code PLACEMENT_VERSION_RETENTION} et qu'aucun résultat
 * ne référence est supprimée ({@link PlacementQuestionnaireRegistry#purgeUnused()}).
 */
@Document(collection = "placement_questionnaires")
public record PlacementQuestionnaireVersion(@Id String version, PlacementDefinition definition, Instant registeredAt,
                                            Instant retiredAt) {

    public PlacementQuestionnaireVersion(String version, PlacementDefinition definition, Instant registeredAt) {
        this(version, definition, registeredAt, null);
    }
}
