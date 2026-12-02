package com.learnai.web;

import com.learnai.auth.AccountLockedException;
import com.learnai.auth.EmailAlreadyUsedException;
import com.learnai.auth.EmailNotVerifiedException;
import com.learnai.auth.InvalidCredentialsException;
import com.learnai.auth.InvalidPasswordException;
import com.learnai.auth.InvalidVerificationTokenException;
import com.learnai.auth.RegistrationRateLimitedException;
import com.learnai.course.CourseLockedException;
import com.learnai.course.CourseNotFoundException;
import com.learnai.placement.InvalidPlacementAnswersException;
import com.learnai.placement.PlacementNotFoundException;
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
                .body(new ApiError("Invalid registration data.", Map.of("password", e.getMessage())));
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

    /** 403 : identifiants corrects, email non confirmé ({@code errors.email} pour l'interface). */
    @ExceptionHandler(EmailNotVerifiedException.class)
    public ResponseEntity<ApiError> handleEmailNotVerified(EmailNotVerifiedException e) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(new ApiError(e.getMessage(), Map.of("email", "Email address not verified.")));
    }

    @ExceptionHandler(InvalidVerificationTokenException.class)
    public ResponseEntity<ApiError> handleInvalidVerificationToken(InvalidVerificationTokenException e) {
        return ResponseEntity.badRequest().body(new ApiError(e.getMessage(), Map.of("token", e.getMessage())));
    }

    @ExceptionHandler(EmailAlreadyUsedException.class)
    public ResponseEntity<ApiError> handleEmailAlreadyUsed(EmailAlreadyUsedException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ApiError(e.getMessage(), Map.of("email", e.getMessage())));
    }

    @ExceptionHandler(RoadmapNotFoundException.class)
    public ResponseEntity<ApiError> handleRoadmapNotFound(RoadmapNotFoundException e) {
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

    @ExceptionHandler(PlacementNotFoundException.class)
    public ResponseEntity<ApiError> handlePlacementNotFound(PlacementNotFoundException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new ApiError(e.getMessage(), Map.of()));
    }
}
