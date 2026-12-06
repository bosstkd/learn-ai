package com.learnai.roadmap;

import java.util.Map;

/**
 * Story #30 : opération d'administration du contenu refusée : {@code status} = 400 (données invalides,
 * {@code errors} par champ), 404 (élément inconnu) ou 409 (règle de publication, élément encore utilisé).
 */
public class ContentAdminException extends RuntimeException {

    public static final String INVALID_COURSE = "Invalid course.";
    public static final String INVALID_STEP = "Invalid step.";
    public static final String INVALID_FLASHCARD = "Invalid flashcard.";
    public static final String STEP_NOT_FOUND = "Step not found.";
    public static final String FLASHCARD_NOT_FOUND = "Flashcard not found.";
    public static final String NO_EXAM = "A course cannot be published without an exam.";
    public static final String NO_CONTENT = "A course cannot be published without content.";
    public static final String PUBLISHED_KEEPS_EXAM = "A published course must keep its exam: unpublish it first.";
    public static final String DELETE_PUBLISHED = "Unpublish the course before deleting it.";
    public static final String DELETE_FROM_FILES = "This course comes from the seed files: unpublish it instead.";
    public static final String STEP_FROM_FILES = "This step comes from the seed files and cannot be deleted.";
    public static final String STEP_HAS_COURSES = "Move or delete the courses of this step first.";
    public static final String STEP_REQUIRED = "Other steps require this step: change their prerequisites first.";
    // Story #114 : rendre la main aux fichiers livrés, relecture des cours gérés en ligne.
    public static final String REVERT_CREATED_ONLINE = "This was created online: there is no delivered file to go back to.";
    public static final String REVERT_NOT_IN_FILES = "This is no longer in the delivered files.";
    public static final String REVIEW_FROM_FILES = "This course uses its delivered file: its review is recorded with "
            + "scripts/course-review.py.";
    public static final String REVIEW_STALE = "The course changed since it was displayed: reload it and review it again.";
    public static final String INVALID_REVIEW = "Invalid review.";
    /** Story #115 : contrôle d'anglais des fichiers livrés (EnglishText) appliqué au contenu géré en ligne. */
    public static final String NOT_ENGLISH = "A course cannot be published until its texts pass the English check.";
    public static final String NOT_REVIEWED = "A human review of the current version is required before publishing "
            + "(CONTENT_REQUIRE_HUMAN_REVIEW).";
    public static final String PUBLISHED_NEEDS_REVIEW = "Unpublish the course before changing it: every change of a "
            + "published course must be reviewed again (CONTENT_REQUIRE_HUMAN_REVIEW).";

    private final int status;
    private final Map<String, String> errors;

    public ContentAdminException(int status, String message) {
        this(status, message, Map.of());
    }

    public ContentAdminException(int status, String message, Map<String, String> errors) {
        super(message);
        this.status = status;
        this.errors = Map.copyOf(errors);
    }

    /** 400 : champ {@code field} invalide. */
    public static ContentAdminException invalid(String message, String field, String detail) {
        return new ContentAdminException(400, message, Map.of(field, detail));
    }

    public int status() {
        return status;
    }

    public Map<String, String> errors() {
        return errors;
    }
}
