package com.learnai.flashcard;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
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
 *   <li>{@code GET /api/admin/review-timing} (ADMIN) => {@link ReviewTiming.Calibration}.</li>
 * </ul>
 */
@RestController
public class ReviewSessionController {

    private final ReviewSessions sessions;

    public ReviewSessionController(ReviewSessions sessions) {
        this.sessions = sessions;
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

    public record SessionRequest(
            @NotBlank(message = "Session id is required.")
            @Size(max = 64, message = "Session id is too long.") String sessionId) {
    }

    /** Séance enregistrée (valeurs mesurées par le serveur) et budget par carte actuel (secondes). */
    public record RecordedSession(int reviewedCards, int verifiedCards, long durationMs, int secondsPerCard) {
    }
}
