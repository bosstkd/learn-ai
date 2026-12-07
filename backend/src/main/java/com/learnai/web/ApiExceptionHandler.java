package com.learnai.web;

import com.learnai.auth.AccountLockedException;
import com.learnai.auth.EmailNotVerifiedException;
import com.learnai.auth.InvalidRegistrationProofException;
import com.learnai.auth.InvalidCredentialsException;
import com.learnai.auth.InvalidPasswordException;
import com.learnai.auth.InvalidVerificationTokenException;
import com.learnai.auth.PasswordChangeRequiredException;
import com.learnai.exam.ExamNotFoundException;
import com.learnai.exam.InvalidExamAnswersException;
import com.learnai.auth.RegistrationRateLimitedException;
import com.learnai.course.CourseLockedException;
import com.learnai.course.CourseNotFoundException;
import com.learnai.placement.InvalidPlacementAnswersException;
import com.learnai.placement.PlacementNotFoundException;
import com.learnai.placement.PlacementQuestionnaireNotFoundException;
import com.learnai.roadmap.RoadmapNotFoundException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class ApiExceptionHandler {

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiError> handleValidation(MethodArgumentNotValidException e) {
        Map<String, String> errors = new LinkedHashMap<>();
        for (FieldError fe : e.getBindingResult().getFieldErrors()) {
            errors.putIfAbsent(fe.getField(), fe.getDefaultMessage());
        }
        return ResponseEntity.badRequest().body(new ApiError("Invalid request data.", errors));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiError> handleUnreadable(HttpMessageNotReadableException e) {
        return ResponseEntity.badRequest().body(new ApiError("Malformed request body.", Map.of()));
    }

    @ExceptionHandler(InvalidPasswordException.class)
    public ResponseEntity<ApiError> handleInvalidPassword(InvalidPasswordException e) {
        return ResponseEntity.badRequest()
                .body(new ApiError("password".equals(e.getField()) ? "Invalid registration data." : "Invalid password.",
                        Map.of(e.getField(), e.getMessage())));
    }

    @ExceptionHandler(InvalidCredentialsException.class)
    public ResponseEntity<ApiError> handleInvalidCredentials(InvalidCredentialsException e) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(new ApiError(e.getMessage(), Map.of()));
    }

    /** 429 + Retry-After (secondes) : trop d'échecs de connexion consécutifs. */
    @ExceptionHandler(AccountLockedException.class)
    public ResponseEntity<ApiError> handleAccountLocked(AccountLockedException e) {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(Math.max(1, e.getRetryAfter().toSeconds())))
                .body(new ApiError(e.getMessage(), Map.of()));
    }

    @ExceptionHandler(RegistrationRateLimitedException.class)
    public ResponseEntity<ApiError> handleRegistrationRateLimited(RegistrationRateLimitedException e) {
        long seconds = (e.getRetryAfter().toMillis() + 999) / 1000; // arrondi supérieur
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(Math.max(1, seconds)))
                .body(new ApiError(e.getMessage(), Map.of()));
    }

    /** 503 : trop de comptes en attente de confirmation (story #96), quel que soit l'email. */
    @ExceptionHandler(com.learnai.auth.SignupsPausedException.class)
    public ResponseEntity<ApiError> handleSignupsPaused(com.learnai.auth.SignupsPausedException e) {
        long seconds = (e.getRetryAfter().toMillis() + 999) / 1000;
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(Math.max(1, seconds)))
                .body(new ApiError(e.getMessage(), Map.of()));
    }

    /** 403 : identifiants corrects, email non confirmé ({@code errors.email} pour l'interface). */
    @ExceptionHandler(EmailNotVerifiedException.class)
    public ResponseEntity<ApiError> handleEmailNotVerified(EmailNotVerifiedException e) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(new ApiError(e.getMessage(), Map.of("email", "Email address not verified.")));
    }

    /** 403 : identifiants corrects, mot de passe à changer ({@code errors.password} pour l'interface). */
    @ExceptionHandler(PasswordChangeRequiredException.class)
    public ResponseEntity<ApiError> handlePasswordChangeRequired(PasswordChangeRequiredException e) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(new ApiError(e.getMessage(), Map.of("password", "Password change required.")));
    }

    @ExceptionHandler(com.learnai.exam.ExamCorrectionNotFoundException.class)
    public ResponseEntity<ApiError> handleExamCorrectionNotFound(com.learnai.exam.ExamCorrectionNotFoundException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new ApiError(e.getMessage(), Map.of()));
    }

    @ExceptionHandler(ExamNotFoundException.class)
    public ResponseEntity<ApiError> handleExamNotFound(ExamNotFoundException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new ApiError(e.getMessage(), Map.of()));
    }

    /** 409 : l'envoi ne correspond pas au dernier tirage de l'examen ; l'interface le recharge. */
    /** Administration de la banque d'examen (story #102). */
    @ExceptionHandler({com.learnai.exam.ExamQuestionNotFoundException.class,
            com.learnai.exam.ExamMergeConflictNotFoundException.class,
            com.learnai.exam.ExpertItemNotFoundException.class})
    public ResponseEntity<ApiError> handleExamAdminNotFound(RuntimeException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new ApiError(e.getMessage(), Map.of()));
    }

    /** Adresse publique des liens des emails refusée (story #96). */
    @ExceptionHandler(com.learnai.auth.InvalidPublicAddressException.class)
    public ResponseEntity<ApiError> handleInvalidPublicAddress(com.learnai.auth.InvalidPublicAddressException e) {
        return ResponseEntity.badRequest().body(new ApiError(e.getMessage(),
                Map.of("url", "Enter an absolute http(s):// address without query string.")));
    }

    /** Gestion des administrateurs (story #103) : 404 compte/administrateur inconnu, 409 propriétaire ou soi-même. */
    @ExceptionHandler(com.learnai.user.AdminRoleException.class)
    public ResponseEntity<ApiError> handleAdminRole(com.learnai.user.AdminRoleException e) {
        return ResponseEntity.status(e.status()).body(new ApiError(e.getMessage(), Map.of()));
    }

    /** Administration du contenu (story #30) : 400 (errors par champ), 404, 409 (règle de publication...). */
    @ExceptionHandler(com.learnai.roadmap.ContentAdminException.class)
    public ResponseEntity<ApiError> handleContentAdmin(com.learnai.roadmap.ContentAdminException e) {
        return ResponseEntity.status(e.status()).body(new ApiError(e.getMessage(), e.errors()));
    }

    @ExceptionHandler(com.learnai.exam.StaleExamEditException.class)
    public ResponseEntity<ApiError> handleStaleExamEdit(com.learnai.exam.StaleExamEditException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(new ApiError(e.getMessage(), Map.of()));
    }

    @ExceptionHandler(com.learnai.exam.InvalidExamQuestionException.class)
    public ResponseEntity<ApiError> handleInvalidExamQuestion(com.learnai.exam.InvalidExamQuestionException e) {
        return ResponseEntity.badRequest().body(new ApiError(e.getMessage(), e.getErrors()));
    }

    @ExceptionHandler(com.learnai.exam.StaleExamException.class)
    public ResponseEntity<ApiError> handleStaleExam(com.learnai.exam.StaleExamException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(new ApiError(e.getMessage(), Map.of()));
    }

    /** 429 + Retry-After : examen repassé moins de 10 minutes après un échec ({@code retryAvailableAt}). */
    @ExceptionHandler(com.learnai.exam.ExamRetryTooSoonException.class)
    public ResponseEntity<ApiError> handleExamRetryTooSoon(com.learnai.exam.ExamRetryTooSoonException e) {
        long seconds = (e.getRetryAfter().toMillis() + 999) / 1000; // arrondi supérieur
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(Math.max(1, seconds)))
                .body(new ApiError(e.getMessage(), Map.of(), null, null, e.getRetryAvailableAt()));
    }

    /** 400 : {@code errors} associe chaque question en défaut à son message. */
    @ExceptionHandler(InvalidExamAnswersException.class)
    public ResponseEntity<ApiError> handleInvalidExamAnswers(InvalidExamAnswersException e) {
        return ResponseEntity.badRequest().body(new ApiError(e.getMessage(), e.getErrors()));
    }

    @ExceptionHandler(InvalidVerificationTokenException.class)
    public ResponseEntity<ApiError> handleInvalidVerificationToken(InvalidVerificationTokenException e) {
        return ResponseEntity.badRequest().body(new ApiError(e.getMessage(), Map.of("token", e.getMessage())));
    }

    @ExceptionHandler(com.learnai.auth.InvalidPasswordResetTokenException.class)
    public ResponseEntity<ApiError> handleInvalidPasswordResetToken(
            com.learnai.auth.InvalidPasswordResetTokenException e) {
        return ResponseEntity.badRequest().body(new ApiError(e.getMessage(), Map.of("token", e.getMessage())));
    }

    @ExceptionHandler(InvalidRegistrationProofException.class)
    public ResponseEntity<ApiError> handleInvalidRegistrationProof(InvalidRegistrationProofException e) {
        return ResponseEntity.badRequest().body(new ApiError(e.getMessage(), Map.of()));
    }

    @ExceptionHandler(RoadmapNotFoundException.class)
    public ResponseEntity<ApiError> handleRoadmapNotFound(RoadmapNotFoundException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new ApiError(e.getMessage(), Map.of()));
    }

    /** 403 : examen demandé avant d'avoir lu toutes les sections ; {@code unreadSections} les liste. */
    @ExceptionHandler(com.learnai.course.CourseNotReadException.class)
    public ResponseEntity<ApiError> handleCourseNotRead(com.learnai.course.CourseNotReadException e) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(new ApiError(e.getMessage(), Map.of(), null, e.getUnreadSections()));
    }

    @ExceptionHandler(com.learnai.course.SectionNotFoundException.class)
    public ResponseEntity<ApiError> handleSectionNotFound(com.learnai.course.SectionNotFoundException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new ApiError(e.getMessage(), Map.of()));
    }

    @ExceptionHandler(CourseNotFoundException.class)
    public ResponseEntity<ApiError> handleCourseNotFound(CourseNotFoundException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new ApiError(e.getMessage(), Map.of()));
    }

    /** 403 : {@code missingPrerequisites} liste les cours prérequis manquants ; {@code errors} reste vide. */
    @ExceptionHandler(CourseLockedException.class)
    public ResponseEntity<ApiError> handleCourseLocked(CourseLockedException e) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(new ApiError(e.getMessage(), Map.of(), e.getMissingPrerequisites()));
    }

    /** 400 : {@code errors} associe chaque question en défaut à son message. */
    @ExceptionHandler(InvalidPlacementAnswersException.class)
    public ResponseEntity<ApiError> handleInvalidPlacement(InvalidPlacementAnswersException e) {
        return ResponseEntity.badRequest().body(new ApiError(e.getMessage(), e.getErrors()));
    }

    /**
     * 409 : écriture simultanée en conflit sur un index unique (deux requêtes concurrentes du même apprenant)
     * non résolue par le service ; filet de sécurité au lieu d'une erreur 500, la requête peut être renvoyée.
     */
    @ExceptionHandler(DuplicateKeyException.class)
    public ResponseEntity<ApiError> handleDuplicateKey(DuplicateKeyException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ApiError("Concurrent update, please retry.", Map.of()));
    }

    @ExceptionHandler(PlacementQuestionnaireNotFoundException.class)
    public ResponseEntity<ApiError> handlePlacementQuestionnaireNotFound(PlacementQuestionnaireNotFoundException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new ApiError(e.getMessage(), Map.of()));
    }

    @ExceptionHandler(PlacementNotFoundException.class)
    public ResponseEntity<ApiError> handlePlacementNotFound(PlacementNotFoundException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new ApiError(e.getMessage(), Map.of()));
    }

    @ExceptionHandler(com.learnai.flashcard.InvalidRatingException.class)
    public ResponseEntity<ApiError> handleInvalidRating(com.learnai.flashcard.InvalidRatingException e) {
        return ResponseEntity.badRequest().body(new ApiError(e.getMessage(),
                Map.of("rating", com.learnai.flashcard.InvalidRatingException.FIELD_MESSAGE)));
    }

    /** 400 : en-tête X-Time-Zone qui n'est pas un fuseau IANA (story #94). */
    @ExceptionHandler(com.learnai.user.InvalidTimeZoneException.class)
    public ResponseEntity<ApiError> handleInvalidTimeZone(com.learnai.user.InvalidTimeZoneException e) {
        return ResponseEntity.badRequest().body(new ApiError(e.getMessage(),
                Map.of("timeZone", com.learnai.user.InvalidTimeZoneException.FIELD_MESSAGE)));
    }

    @ExceptionHandler(com.learnai.flashcard.FlashcardNotFoundException.class)
    public ResponseEntity<ApiError> handleFlashcardNotFound(com.learnai.flashcard.FlashcardNotFoundException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new ApiError(e.getMessage(), Map.of()));
    }

    /** 403 : carte d'un cours non encore validé (pas dans le paquet de l'apprenant). */
    @ExceptionHandler(com.learnai.flashcard.FlashcardNotInDeckException.class)
    public ResponseEntity<ApiError> handleFlashcardNotInDeck(com.learnai.flashcard.FlashcardNotInDeckException e) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(new ApiError(e.getMessage(), Map.of()));
    }

    /** 409 : carte pas encore due (déjà révisée) ; l'interface passe à la suivante. */
    @ExceptionHandler(com.learnai.flashcard.FlashcardNotDueException.class)
    public ResponseEntity<ApiError> handleFlashcardNotDue(com.learnai.flashcard.FlashcardNotDueException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(new ApiError(e.getMessage(), Map.of()));
    }

    /** 404 : section sans question de rappel (story #56). */
    @ExceptionHandler(com.learnai.recall.RecallQuestionNotFoundException.class)
    public ResponseEntity<ApiError> handleRecallNotFound(com.learnai.recall.RecallQuestionNotFoundException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new ApiError(e.getMessage(), Map.of()));
    }

    /** 409 : question de rappel qui n'est plus rattachée à la section ; l'interface en recharge une. */
    @ExceptionHandler(com.learnai.recall.StaleRecallQuestionException.class)
    public ResponseEntity<ApiError> handleStaleRecall(com.learnai.recall.StaleRecallQuestionException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(new ApiError(e.getMessage(), Map.of()));
    }

    /** 400 : réponse de rappel absente ou invalide ({@code errors.answer} ou {@code errors.questionId}). */
    @ExceptionHandler(com.learnai.recall.InvalidRecallAnswerException.class)
    public ResponseEntity<ApiError> handleInvalidRecall(com.learnai.recall.InvalidRecallAnswerException e) {
        String message = switch (e.getField()) {
            case "answer" -> "Please give an answer.";
            case "questionIds" -> "List the questions you skip.";
            default -> "Unknown question.";
        };
        return ResponseEntity.badRequest().body(new ApiError(e.getMessage(), Map.of(e.getField(), message)));
    }
}
