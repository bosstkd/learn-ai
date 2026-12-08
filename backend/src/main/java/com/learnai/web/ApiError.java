package com.learnai.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.learnai.course.CourseNotReadException.UnreadSection;
import com.learnai.error.CodedException;
import com.learnai.error.ErrorCode;
import com.learnai.error.FieldErrors;
import com.learnai.roadmap.RoadmapResponse.Prerequisite;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Format d'erreur commun de l'API : {@code code} STABLE ({@link ErrorCode}, story #117 : le front traduit
 * {@code errors.<code>}) + message global anglais de secours + erreurs par champ ({@code errors}, toujours présent,
 * vide si l'erreur ne concerne aucun champ ; {@code fieldCodes}/{@code fieldParams} = codes et paramètres de ces
 * erreurs, absents si vides). {@code params} : paramètres nommés du message ({@code minutes}…), absent si vide.
 * {@code missingPrerequisites} : champ métier dédié au 403 « cours verrouillé » (cours prérequis non validés,
 * dans l'ordre du parcours) ; absent du JSON pour les autres erreurs.
 * {@code unreadSections} : champ métier dédié au 403 « examen avant la fin de la lecture » (sections du cours non
 * lues, dans l'ordre) ; absent du JSON pour les autres erreurs.
 * {@code retryAvailableAt} : champ métier dédié au 429 « examen repassé trop tôt après un échec » (story #23) ;
 * absent du JSON pour les autres erreurs.
 */
public record ApiError(String code, String message, Map<String, String> errors,
                       @JsonInclude(JsonInclude.Include.NON_NULL) List<Prerequisite> missingPrerequisites,
                       @JsonInclude(JsonInclude.Include.NON_NULL) List<UnreadSection> unreadSections,
                       @JsonInclude(JsonInclude.Include.NON_NULL) Instant retryAvailableAt,
                       @JsonInclude(JsonInclude.Include.NON_EMPTY) Map<String, Object> params,
                       @JsonInclude(JsonInclude.Include.NON_EMPTY) Map<String, String> fieldCodes,
                       @JsonInclude(JsonInclude.Include.NON_EMPTY) Map<String, Map<String, Object>> fieldParams) {

    /** Erreur sans champ ni paramètre. */
    public static ApiError of(ErrorCode code) {
        return new ApiError(code.name(), code.message(), Map.of(), null, null, null, Map.of(), Map.of(), Map.of());
    }

    /** Erreur avec erreurs de champ codées. */
    public static ApiError of(ErrorCode code, FieldErrors fields) {
        return new ApiError(code.name(), code.message(), fields.messages(), null, null, null, Map.of(),
                fields.codes(), fields.params());
    }

    /** Exception métier : code, message (anglais), paramètres et erreurs de champ de l'exception. */
    public static ApiError of(CodedException e) {
        FieldErrors fields = e.fieldErrors();
        return new ApiError(e.code().name(), e.getMessage(), fields.messages(), null, null, null, e.params(),
                fields.codes(), fields.params());
    }

    /** Même erreur, erreurs de champ remplacées. */
    public ApiError withFields(FieldErrors fields) {
        return new ApiError(code, message, fields.messages(), missingPrerequisites, unreadSections, retryAvailableAt,
                params, fields.codes(), fields.params());
    }

    public ApiError withMissingPrerequisites(List<Prerequisite> missing) {
        return new ApiError(code, message, errors, missing, unreadSections, retryAvailableAt, params, fieldCodes,
                fieldParams);
    }

    public ApiError withUnreadSections(List<UnreadSection> unread) {
        return new ApiError(code, message, errors, missingPrerequisites, unread, retryAvailableAt, params, fieldCodes,
                fieldParams);
    }

    public ApiError withRetryAvailableAt(Instant at) {
        return new ApiError(code, message, errors, missingPrerequisites, unreadSections, at, params, fieldCodes,
                fieldParams);
    }
}
