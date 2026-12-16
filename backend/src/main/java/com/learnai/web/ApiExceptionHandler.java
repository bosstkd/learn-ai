package com.learnai.web;

import com.learnai.auth.AccountLockedException;
import com.learnai.auth.EmailNotVerifiedException;
import com.learnai.auth.InvalidCredentialsException;
import com.learnai.auth.InvalidPasswordException;
import com.learnai.auth.InvalidRegistrationProofException;
import com.learnai.auth.InvalidVerificationTokenException;
import com.learnai.auth.PasswordChangeRequiredException;
import com.learnai.auth.RegistrationRateLimitedException;
import com.learnai.course.CourseLockedException;
import com.learnai.course.CourseNotFoundException;
import com.learnai.error.CodedException;
import com.learnai.error.ErrorCode;
import com.learnai.error.FieldErrors;
import com.learnai.exam.ExamNotFoundException;
import com.learnai.exam.InvalidExamAnswersException;
import com.learnai.placement.InvalidPlacementAnswersException;
import com.learnai.placement.PlacementNotFoundException;
import com.learnai.placement.PlacementQuestionnaireNotFoundException;
import com.learnai.roadmap.RoadmapNotFoundException;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Erreurs de l'API au format {@link ApiError}. Story #117 : chaque réponse porte un {@code code} stable
 * ({@link ErrorCode}) ; les exceptions métier ({@link CodedException}) fournissent code, paramètres et erreurs de
 * champ codées ; aucun texte n'est écrit ici (messages anglais = ceux des codes).
 */
@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Set<String> PASSWORD_FIELDS = Set.of("password", "newPassword");

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiError> handleValidation(MethodArgumentNotValidException e) {
        Map<String, String> messages = new LinkedHashMap<>();
        Map<String, String> codes = new LinkedHashMap<>();
        for (FieldError fe : e.getBindingResult().getFieldErrors()) {
            if (messages.putIfAbsent(fe.getField(), fe.getDefaultMessage()) == null) {
                codes.put(fe.getField(), fieldCode(fe.getField(), fe.getCode()).name());
            }
        }
        ApiError body = ApiError.of(ErrorCode.VALIDATION_FAILED);
        return ResponseEntity.badRequest().body(new ApiError(body.code(), body.message(), messages, null, null, null,
                Map.of(), codes, Map.of()));
    }

    /** Code d'une erreur de validation Jakarta (le message anglais de l'annotation reste dans {@code errors}). Pur. */
    static ErrorCode fieldCode(String field, String constraint) {
        if (constraint == null) {
            return ErrorCode.FIELD_INVALID;
        }
        return switch (constraint) {
            case "NotBlank", "NotNull", "NotEmpty" -> ErrorCode.FIELD_REQUIRED;
            case "Email" -> ErrorCode.FIELD_INVALID_EMAIL;
            case "Size", "Pattern" -> PASSWORD_FIELDS.contains(field) ? ErrorCode.FIELD_PASSWORD_POLICY
                    : ErrorCode.FIELD_INVALID;
            default -> ErrorCode.FIELD_INVALID;
        };
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiError> handleUnreadable(HttpMessageNotReadableException e) {
        return ResponseEntity.badRequest().body(ApiError.of(ErrorCode.MALFORMED_REQUEST));
    }

    private static ResponseEntity<ApiError> respond(HttpStatus status, CodedException e) {
        return ResponseEntity.status(status).body(ApiError.of(e));
    }

    private static ResponseEntity<ApiError> retryLater(HttpStatus status, Duration retryAfter, ApiError body) {
        long seconds = (retryAfter.toMillis() + 999) / 1000; // arrondi supérieur
        return ResponseEntity.status(status)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(Math.max(1, seconds)))
                .body(body);
    }

    // ------------------------------------------------------------------ 400

    @ExceptionHandler({InvalidPasswordException.class, InvalidExamAnswersException.class,
            InvalidPlacementAnswersException.class, InvalidRegistrationProofException.class,
            com.learnai.exam.InvalidExamQuestionException.class,
            com.learnai.recall.InvalidRecallAnswerException.class,
            com.learnai.quiz.InvalidQuizAnswerException.class,
            com.learnai.exercise.InvalidCodeSubmissionException.class})
    public ResponseEntity<ApiError> handleBadRequest(CodedException e) {
        return respond(HttpStatus.BAD_REQUEST, e);
    }

    @ExceptionHandler(InvalidVerificationTokenException.class)
    public ResponseEntity<ApiError> handleInvalidVerificationToken(InvalidVerificationTokenException e) {
        return ResponseEntity.badRequest()
                .body(ApiError.of(e).withFields(FieldErrors.of("token", ErrorCode.AUTH_VERIFICATION_TOKEN_INVALID)));
    }

    @ExceptionHandler(com.learnai.auth.InvalidPasswordResetTokenException.class)
    public ResponseEntity<ApiError> handleInvalidPasswordResetToken(
            com.learnai.auth.InvalidPasswordResetTokenException e) {
        return ResponseEntity.badRequest()
                .body(ApiError.of(e).withFields(FieldErrors.of("token", ErrorCode.AUTH_RESET_TOKEN_INVALID)));
    }

    /** Story #146 : lien de désinscription des rappels invalide. */
    @ExceptionHandler(com.learnai.reminder.InvalidUnsubscribeTokenException.class)
    public ResponseEntity<ApiError> handleInvalidUnsubscribeToken(
            com.learnai.reminder.InvalidUnsubscribeTokenException e) {
        return ResponseEntity.badRequest()
                .body(ApiError.of(e).withFields(FieldErrors.of("token", ErrorCode.REVIEW_REMINDER_UNSUBSCRIBE_INVALID)));
    }

    /** Adresse publique des liens des emails refusée (story #96). */
    @ExceptionHandler(com.learnai.auth.InvalidPublicAddressException.class)
    public ResponseEntity<ApiError> handleInvalidPublicAddress(com.learnai.auth.InvalidPublicAddressException e) {
        return ResponseEntity.badRequest()
                .body(ApiError.of(e).withFields(FieldErrors.of("url", ErrorCode.AUTH_PUBLIC_ADDRESS_FORMAT)));
    }

    @ExceptionHandler(com.learnai.flashcard.InvalidRatingException.class)
    public ResponseEntity<ApiError> handleInvalidRating(com.learnai.flashcard.InvalidRatingException e) {
        return ResponseEntity.badRequest()
                .body(ApiError.of(e).withFields(FieldErrors.of("rating", ErrorCode.FLASHCARD_RATING_CHOICES)));
    }

    /** 400 : en-tête X-Time-Zone qui n'est pas un fuseau IANA (story #94). */
    @ExceptionHandler(com.learnai.user.InvalidTimeZoneException.class)
    public ResponseEntity<ApiError> handleInvalidTimeZone(com.learnai.user.InvalidTimeZoneException e) {
        return ResponseEntity.badRequest()
                .body(ApiError.of(e).withFields(FieldErrors.of("timeZone", ErrorCode.TIME_ZONE_FORMAT)));
    }

    // ------------------------------------------------------------------ 401 / 403

    @ExceptionHandler(InvalidCredentialsException.class)
    public ResponseEntity<ApiError> handleInvalidCredentials(InvalidCredentialsException e) {
        return respond(HttpStatus.UNAUTHORIZED, e);
    }

    /** 403 : identifiants corrects, email non confirmé ({@code errors.email} pour l'interface). */
    @ExceptionHandler(EmailNotVerifiedException.class)
    public ResponseEntity<ApiError> handleEmailNotVerified(EmailNotVerifiedException e) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(ApiError.of(e).withFields(FieldErrors.of("email", ErrorCode.AUTH_EMAIL_NOT_VERIFIED_FIELD)));
    }

    /** 403 : identifiants corrects, mot de passe à changer ({@code errors.password} pour l'interface). */
    @ExceptionHandler(PasswordChangeRequiredException.class)
    public ResponseEntity<ApiError> handlePasswordChangeRequired(PasswordChangeRequiredException e) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(ApiError.of(e)
                .withFields(FieldErrors.of("password", ErrorCode.AUTH_PASSWORD_CHANGE_REQUIRED_FIELD)));
    }

    /** 403 : examen demandé avant d'avoir lu toutes les sections ; {@code unreadSections} les liste. */
    @ExceptionHandler(com.learnai.course.CourseNotReadException.class)
    public ResponseEntity<ApiError> handleCourseNotRead(com.learnai.course.CourseNotReadException e) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(ApiError.of(e).withUnreadSections(e.getUnreadSections()));
    }

    /** 403 : {@code missingPrerequisites} liste les cours prérequis manquants ; {@code errors} reste vide. */
    @ExceptionHandler(CourseLockedException.class)
    public ResponseEntity<ApiError> handleCourseLocked(CourseLockedException e) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(ApiError.of(e).withMissingPrerequisites(e.getMissingPrerequisites()));
    }

    /** 403 : carte d'un cours non encore validé (pas dans le paquet de l'apprenant). */
    @ExceptionHandler(com.learnai.flashcard.FlashcardNotInDeckException.class)
    public ResponseEntity<ApiError> handleFlashcardNotInDeck(com.learnai.flashcard.FlashcardNotInDeckException e) {
        return respond(HttpStatus.FORBIDDEN, e);
    }

    // ------------------------------------------------------------------ 404

    @ExceptionHandler({ExamNotFoundException.class, com.learnai.exam.ExamCorrectionNotFoundException.class,
            com.learnai.exam.ExamQuestionNotFoundException.class,
            com.learnai.exam.ExamMergeConflictNotFoundException.class,
            com.learnai.exam.ExpertItemNotFoundException.class, RoadmapNotFoundException.class,
            com.learnai.course.SectionNotFoundException.class, CourseNotFoundException.class,
            PlacementQuestionnaireNotFoundException.class, PlacementNotFoundException.class,
            com.learnai.flashcard.FlashcardNotFoundException.class,
            com.learnai.flashcard.ReviewSessionNotFoundException.class,
            com.learnai.recall.RecallQuestionNotFoundException.class,
            com.learnai.glossary.GlossaryTermNotFoundException.class,
            com.learnai.quiz.QuizQuestionNotFoundException.class, com.learnai.quiz.EmptyReviewQuizException.class,
            com.learnai.quiz.WeeklyQuizLockedException.class,
            com.learnai.exercise.CodeExerciseNotFoundException.class})
    public ResponseEntity<ApiError> handleNotFound(CodedException e) {
        return respond(HttpStatus.NOT_FOUND, e);
    }

    // ------------------------------------------------------------------ 409

    /** 409 : tirage d'examen, question de rappel, carte ou élément d'administration plus à jour. */
    @ExceptionHandler({com.learnai.exam.StaleExamException.class, com.learnai.exam.StaleExamEditException.class,
            com.learnai.flashcard.FlashcardNotDueException.class,
            com.learnai.recall.StaleRecallQuestionException.class,
            com.learnai.quiz.WeeklyQuizStaleException.class,
            com.learnai.exercise.ExerciseValidationNotAvailableException.class})
    public ResponseEntity<ApiError> handleConflict(CodedException e) {
        return respond(HttpStatus.CONFLICT, e);
    }

    /**
     * 409 : écriture simultanée en conflit sur un index unique (deux requêtes concurrentes du même apprenant)
     * non résolue par le service ; filet de sécurité au lieu d'une erreur 500, la requête peut être renvoyée.
     */
    @ExceptionHandler(DuplicateKeyException.class)
    public ResponseEntity<ApiError> handleDuplicateKey(DuplicateKeyException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiError.of(ErrorCode.CONCURRENT_UPDATE));
    }

    // ------------------------------------------------------------------ statut porté par l'exception

    /** Gestion des administrateurs (story #103) : 404 compte/administrateur inconnu, 409 propriétaire ou soi-même. */
    @ExceptionHandler(com.learnai.user.AdminRoleException.class)
    public ResponseEntity<ApiError> handleAdminRole(com.learnai.user.AdminRoleException e) {
        return ResponseEntity.status(e.status()).body(ApiError.of(e));
    }

    /** Administration du contenu (story #30) : 400 (errors par champ), 404, 409 (règle de publication...). */
    @ExceptionHandler(com.learnai.roadmap.ContentAdminException.class)
    public ResponseEntity<ApiError> handleContentAdmin(com.learnai.roadmap.ContentAdminException e) {
        return ResponseEntity.status(e.status()).body(ApiError.of(e));
    }

    /** Story #145 : glossaire en ligne : 400 (errors par champ) ou 409 (terme livré). */
    @ExceptionHandler(com.learnai.glossary.GlossaryAdminException.class)
    public ResponseEntity<ApiError> handleGlossaryAdmin(com.learnai.glossary.GlossaryAdminException e) {
        return ResponseEntity.status(e.status()).body(ApiError.of(e));
    }

    /** Story #249 : tests cachés d'un exercice : 400 (errors par champ) ou 409 (liste modifiée depuis sa lecture). */
    @ExceptionHandler(com.learnai.exercise.HiddenTestsAdminException.class)
    public ResponseEntity<ApiError> handleHiddenTestsAdmin(com.learnai.exercise.HiddenTestsAdminException e) {
        return ResponseEntity.status(e.status()).body(ApiError.of(e));
    }

    // ------------------------------------------------------------------ 429 / 503 + Retry-After

    /** 429 + Retry-After (secondes) : trop d'échecs de connexion consécutifs. */
    @ExceptionHandler(AccountLockedException.class)
    public ResponseEntity<ApiError> handleAccountLocked(AccountLockedException e) {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(Math.max(1, e.getRetryAfter().toSeconds())))
                .body(ApiError.of(e));
    }

    @ExceptionHandler(RegistrationRateLimitedException.class)
    public ResponseEntity<ApiError> handleRegistrationRateLimited(RegistrationRateLimitedException e) {
        return retryLater(HttpStatus.TOO_MANY_REQUESTS, e.getRetryAfter(), ApiError.of(e));
    }

    /** 503 : trop de comptes en attente de confirmation (story #96), quel que soit l'email. */
    @ExceptionHandler(com.learnai.auth.SignupsPausedException.class)
    public ResponseEntity<ApiError> handleSignupsPaused(com.learnai.auth.SignupsPausedException e) {
        return retryLater(HttpStatus.SERVICE_UNAVAILABLE, e.getRetryAfter(), ApiError.of(e));
    }

    /** Story #61 : 429, exécution précédente du même apprenant pas encore finie. */
    @ExceptionHandler(com.learnai.exercise.CodeRunInProgressException.class)
    public ResponseEntity<ApiError> handleCodeRunInProgress(com.learnai.exercise.CodeRunInProgressException e) {
        return retryLater(HttpStatus.TOO_MANY_REQUESTS, java.time.Duration.ofSeconds(2), ApiError.of(e));
    }

    /** Story #61 : 503 + Retry-After, bac à sable arrêté, sans réponse ou saturé. */
    @ExceptionHandler(com.learnai.exercise.CodeSandboxUnavailableException.class)
    public ResponseEntity<ApiError> handleCodeSandboxUnavailable(
            com.learnai.exercise.CodeSandboxUnavailableException e) {
        return retryLater(HttpStatus.SERVICE_UNAVAILABLE, e.getRetryAfter(), ApiError.of(e));
    }

    /** Story #250 : 429 + Retry-After, trop d'exécutions de code par l'apprenant ({@code seconds}). */
    @ExceptionHandler(com.learnai.exercise.CodeRunRateLimitedException.class)
    public ResponseEntity<ApiError> handleCodeRunRateLimited(com.learnai.exercise.CodeRunRateLimitedException e) {
        return retryLater(HttpStatus.TOO_MANY_REQUESTS, e.getRetryAfter(), ApiError.of(e));
    }

    /** Story #250 : 503 + Retry-After, service d'exécution Python occupé ou arrêté. */
    @ExceptionHandler(com.learnai.exercise.PythonRunnerUnavailableException.class)
    public ResponseEntity<ApiError> handlePythonRunnerUnavailable(
            com.learnai.exercise.PythonRunnerUnavailableException e) {
        return retryLater(HttpStatus.SERVICE_UNAVAILABLE, e.getRetryAfter(), ApiError.of(e));
    }

    /** 429 + Retry-After : examen repassé avant la fin du délai après un échec ({@code retryAvailableAt}). */
    @ExceptionHandler(com.learnai.exam.ExamRetryTooSoonException.class)
    public ResponseEntity<ApiError> handleExamRetryTooSoon(com.learnai.exam.ExamRetryTooSoonException e) {
        return retryLater(HttpStatus.TOO_MANY_REQUESTS, e.getRetryAfter(),
                ApiError.of(e).withRetryAvailableAt(e.getRetryAvailableAt()));
    }
}
