package com.learnai.flashcard;

import com.learnai.user.User;
import com.learnai.user.UserRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Story #125/#126 : séances de révision mesurées PAR LE SERVEUR (authentifié).
 * <ul>
 *   <li>la séance est OUVERTE par {@code GET /api/reviews/due} (champ {@code sessionId}, heure serveur) ;</li>
 *   <li>{@code POST /api/reviews/sessions} {@code {sessionId}} => 201 {@code {reviewedCards, verifiedCards,
 *       durationMs, secondsPerCard}} : notes et durée comptées par le serveur (du démarrage à la dernière note
 *       enregistrée) ; 404 {@code REVIEW_SESSION_NOT_FOUND} si inconnue, déjà enregistrée ou expirée ;</li>
 *   <li>{@code GET /api/admin/review-timing} (ADMIN) => {@link ReviewTiming.Calibration} ;</li>
 *   <li>story #138 : {@code PUT /api/admin/review-timing/thresholds} {@code {minSessions, minLearners,
 *       maxSecondsPerCard}} (ADMIN) => seuils revus, appliqués, tracés (qui, quand, mesures du moment) ; 400
 *       errors par champ ; {@code DELETE} => retour aux seuils de la configuration.</li>
 * </ul>
 */
@RestController
public class ReviewSessionController {

    private final ReviewSessions sessions;
    private final UserRepository users;

    public ReviewSessionController(ReviewSessions sessions, UserRepository users) {
        this.sessions = sessions;
        this.users = users;
    }

    @PostMapping("/api/reviews/sessions")
    @ResponseStatus(HttpStatus.CREATED)
    public RecordedSession record(@AuthenticationPrincipal String userId,
                                  @Valid @RequestBody SessionRequest request) {
        ReviewSession saved = sessions.record(userId, request.sessionId());
        int budget = sessions.calibration().secondsPerCard();
        return saved == null ? new RecordedSession(0, 0, 0, budget)
                : new RecordedSession(saved.reviewedCards(), saved.verifiedCards(), saved.durationMs(), budget);
    }

    @GetMapping("/api/admin/review-timing")
    public ReviewTiming.Calibration timing() {
        return sessions.calibration();
    }

    @PutMapping("/api/admin/review-timing/thresholds")
    public ReviewTiming.Calibration reviewThresholds(@AuthenticationPrincipal String userId,
                                                     @Valid @RequestBody ThresholdsRequest request) {
        String by = users.findById(userId).map(User::getEmail).orElse(userId);
        return sessions.reviewThresholds(new ReviewTiming.Thresholds(request.minSessions(), request.minLearners(),
                request.maxSecondsPerCard()), by);
    }

    @DeleteMapping("/api/admin/review-timing/thresholds")
    public ReviewTiming.Calibration resetThresholds() {
        return sessions.resetThresholds();
    }

    /** Story #138 : seuils revus (bornes larges : 1 séance / 1 apprenant / 1 s minimum, 1 h par carte maximum). */
    public record ThresholdsRequest(
            @NotNull(message = "Minimum sessions is required.")
            @Min(value = 1, message = "Minimum sessions must be at least 1.")
            @Max(value = 100000, message = "Minimum sessions must be at most 100000.") Integer minSessions,
            @NotNull(message = "Minimum learners is required.")
            @Min(value = 1, message = "Minimum learners must be at least 1.")
            @Max(value = 100000, message = "Minimum learners must be at most 100000.") Integer minLearners,
            @NotNull(message = "Maximum seconds per card is required.")
            @Min(value = 1, message = "Maximum seconds per card must be at least 1.")
            @Max(value = 3600, message = "Maximum seconds per card must be at most 3600.") Integer maxSecondsPerCard) {
    }

    public record SessionRequest(
            @NotBlank(message = "Session id is required.")
            @Size(max = 64, message = "Session id is too long.") String sessionId) {
    }

    /** Séance enregistrée (valeurs mesurées par le serveur) et budget par carte actuel (secondes). */
    public record RecordedSession(int reviewedCards, int verifiedCards, long durationMs, int secondsPerCard) {
    }
}
