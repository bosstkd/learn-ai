package com.learnai.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.learnai.roadmap.RoadmapResponse.Prerequisite;
import java.util.List;
import java.util.Map;

/**
 * Format d'erreur commun de l'API : message global + erreurs par champ ({@code errors}, toujours présent, vide
 * si l'erreur ne concerne aucun champ).
 * {@code missingPrerequisites} : champ métier dédié au 403 « cours verrouillé » (cours prérequis non validés,
 * dans l'ordre du parcours) ; absent du JSON pour les autres erreurs.
 */
public record ApiError(String message, Map<String, String> errors,
                       @JsonInclude(JsonInclude.Include.NON_NULL) List<Prerequisite> missingPrerequisites) {

    public ApiError(String message, Map<String, String> errors) {
        this(message, errors, null);
    }
}
