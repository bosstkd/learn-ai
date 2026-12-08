package com.learnai.flashcard;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Story #125 : {@code POST /api/reviews/sessions} {@code {roadmapId?, reviewedCards, durationMs}} (authentifié)
 * enregistre la durée d'une séance terminée => 201 {@code {reviewedCards, verifiedCards, durationMs,
 * secondsPerCard}} ; {@code GET /api/admin/review-timing} (ADMIN) => {@link ReviewTiming.Calibration}.
 */
@RestController
public class ReviewSessionController {

    /** Plus longue séance acceptée (au-delà : onglet oublié, mesure sans valeur). */
    static final long MAX_DURATION_MS = 4L * 3600 * 1000;

    private final ReviewSessions sessions;

    public ReviewSessionController(ReviewSessions sessions) {
        this.sessions = sessions;
    }

    @PostMapping("/api/reviews/sessions")
    @ResponseStatus(HttpStatus.CREATED)
    public RecordedSession record(@AuthenticationPrincipal String userId,
                                  @Valid @RequestBody SessionRequest request) {
        ReviewSession saved = sessions.record(userId, request.roadmapId(), request.reviewedCards(),
                request.durationMs());
        return new RecordedSession(saved.reviewedCards(), saved.verifiedCards(), saved.durationMs(),
                sessions.calibration().secondsPerCard());
    }

    @GetMapping("/api/admin/review-timing")
    public ReviewTiming.Calibration timing() {
        return sessions.calibration();
    }

    public record SessionRequest(
            @Size(max = 100, message = "Roadmap id is too long.") String roadmapId,
            @NotNull(message = "Reviewed cards are required.")
            @Min(value = 1, message = "Reviewed cards must be between 1 and 1000.")
            @Max(value = 1000, message = "Reviewed cards must be between 1 and 1000.") Integer reviewedCards,
            @NotNull(message = "Duration is required.")
            @Min(value = 1000, message = "Duration must be between 1 second and 4 hours.")
            @Max(value = MAX_DURATION_MS, message = "Duration must be between 1 second and 4 hours.") Long durationMs) {
    }

    /** Séance enregistrée et budget par carte actuel (secondes). */
    public record RecordedSession(int reviewedCards, int verifiedCards, long durationMs, int secondsPerCard) {
    }
}
