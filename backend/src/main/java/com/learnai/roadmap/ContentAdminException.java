package com.learnai.roadmap;

import com.learnai.error.CodedException;
import com.learnai.error.ErrorCode;
import com.learnai.error.FieldErrors;
import java.util.Map;

/**
 * Story #30 : opération d'administration du contenu refusée : {@code status} = 400 (données invalides,
 * {@code errors} par champ), 404 (élément inconnu) ou 409 (règle de publication, élément encore utilisé).
 * Story #117 : message = {@link ErrorCode} ; les constantes ci-dessous (messages anglais) restent pour les tests.
 */
public class ContentAdminException extends CodedException {

    public static final String INVALID_COURSE = ErrorCode.CONTENT_INVALID_COURSE.message();
    public static final String INVALID_STEP = ErrorCode.CONTENT_INVALID_STEP.message();
    public static final String INVALID_FLASHCARD = ErrorCode.CONTENT_INVALID_FLASHCARD.message();
    public static final String STEP_NOT_FOUND = ErrorCode.CONTENT_STEP_NOT_FOUND.message();
    public static final String FLASHCARD_NOT_FOUND = ErrorCode.CONTENT_FLASHCARD_NOT_FOUND.message();
    public static final String NO_EXAM = ErrorCode.CONTENT_NO_EXAM.message();
    public static final String NO_CONTENT = ErrorCode.CONTENT_NO_CONTENT.message();
    public static final String PUBLISHED_KEEPS_EXAM = ErrorCode.CONTENT_PUBLISHED_KEEPS_EXAM.message();
    public static final String DELETE_PUBLISHED = ErrorCode.CONTENT_DELETE_PUBLISHED.message();
    public static final String DELETE_FROM_FILES = ErrorCode.CONTENT_DELETE_FROM_FILES.message();
    public static final String STEP_FROM_FILES = ErrorCode.CONTENT_STEP_FROM_FILES.message();
    public static final String STEP_HAS_COURSES = ErrorCode.CONTENT_STEP_HAS_COURSES.message();
    public static final String STEP_REQUIRED = ErrorCode.CONTENT_STEP_REQUIRED.message();
    public static final String REVERT_CREATED_ONLINE = ErrorCode.CONTENT_REVERT_CREATED_ONLINE.message();
    public static final String REVERT_NOT_IN_FILES = ErrorCode.CONTENT_REVERT_NOT_IN_FILES.message();
    public static final String REVIEW_FROM_FILES = ErrorCode.CONTENT_REVIEW_FROM_FILES.message();
    public static final String REVIEW_STALE = ErrorCode.CONTENT_REVIEW_STALE.message();
    public static final String INVALID_REVIEW = ErrorCode.CONTENT_INVALID_REVIEW.message();
    public static final String NOT_ENGLISH = ErrorCode.CONTENT_NOT_ENGLISH.message();
    public static final String NOT_REVIEWED = ErrorCode.CONTENT_NOT_REVIEWED.message();
    public static final String PUBLISHED_NEEDS_REVIEW = ErrorCode.CONTENT_PUBLISHED_NEEDS_REVIEW.message();

    private final int status;

    public ContentAdminException(int status, ErrorCode code) {
        this(status, code, FieldErrors.none());
    }

    public ContentAdminException(int status, ErrorCode code, FieldErrors errors) {
        super(code, errors);
        this.status = status;
    }

    /** Story #127 : refus paramétré (ex. {@code CONTENT_EXAM_TOO_SMALL} et {@code min}). */
    public ContentAdminException(int status, ErrorCode code, Map<String, ?> params, FieldErrors errors) {
        super(code, params, errors);
        this.status = status;
    }

    /** 400 : un seul champ en défaut. */
    public static ContentAdminException invalid(ErrorCode code, String field, ErrorCode detail) {
        return invalid(code, field, detail, Map.of());
    }

    public static ContentAdminException invalid(ErrorCode code, String field, ErrorCode detail, Map<String, ?> params) {
        return new ContentAdminException(400, code, FieldErrors.of(field, detail, params));
    }

    /** 400 : texte d'un validateur de contenu (anglais) repris tel quel ({@link ErrorCode#CONTENT_REJECTED}). */
    public static ContentAdminException rejected(ErrorCode code, String field, String detail) {
        return invalid(code, field, ErrorCode.CONTENT_REJECTED, Map.of("detail", String.valueOf(detail)));
    }

    public int status() {
        return status;
    }

    /** Message anglais par champ. */
    public Map<String, String> errors() {
        return fieldErrors().messages();
    }
}
