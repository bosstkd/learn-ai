package com.learnai.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.learnai.course.CourseNotReadException.UnreadSection;
import com.learnai.roadmap.RoadmapResponse.Prerequisite;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Format d'erreur commun de l'API : message global + erreurs par champ ({@code errors}, toujours présent, vide
 * si l'erreur ne concerne aucun champ).
 * {@code missingPrerequisites} : champ métier dédié au 403 « cours verrouillé » (cours prérequis non validés,
 * dans l'ordre du parcours) ; absent du JSON pour les autres erreurs.
 * {@code unreadSections} : champ métier dédié au 403 « examen avant la fin de la lecture » (sections du cours non
 * lues, dans l'ordre) ; absent du JSON pour les autres erreurs.
 * {@code retryAvailableAt} : champ métier dédié au 429 « examen repassé trop tôt après un échec » (story #23) ;
 * absent du JSON pour les autres erreurs.
 */
public record ApiError(String message, Map<String, String> errors,
                       @JsonInclude(JsonInclude.Include.NON_NULL) List<Prerequisite> missingPrerequisites,
                       @JsonInclude(JsonInclude.Include.NON_NULL) List<UnreadSection> unreadSections,
                       @JsonInclude(JsonInclude.Include.NON_NULL) Instant retryAvailableAt) {

    public ApiError(String message, Map<String, String> errors) {
        this(message, errors, null, null, null);
    }

    public ApiError(String message, Map<String, String> errors, List<Prerequisite> missingPrerequisites) {
        this(message, errors, missingPrerequisites, null, null);
    }

    public ApiError(String message, Map<String, String> errors, List<Prerequisite> missingPrerequisites,
                    List<UnreadSection> unreadSections) {
        this(message, errors, missingPrerequisites, unreadSections, null);
    }
}
