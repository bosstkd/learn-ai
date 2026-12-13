package com.learnai.reminder;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Story #32 : préférences de rappel de révision du compte connecté. {@code GET /api/me/review-reminders} =>
 * {@link ReviewReminderSettings} ; {@code PUT {enabled, hour}} (heure 0..23, sinon 400 errors{hour|enabled}) =>
 * mêmes préférences. Compte supprimé entre-temps => 401.
 */
@RestController
@RequestMapping("/api/me/review-reminders")
public class ReviewReminderController {

    private final ReviewReminderPreferences preferences;

    public ReviewReminderController(ReviewReminderPreferences preferences) {
        this.preferences = preferences;
    }

    @GetMapping
    public ResponseEntity<ReviewReminderSettings> get(@AuthenticationPrincipal String userId) {
        ReviewReminderSettings settings = userId == null ? null : preferences.get(userId);
        return settings == null ? ResponseEntity.status(HttpStatus.UNAUTHORIZED).build() : ResponseEntity.ok(settings);
    }

    @PutMapping
    public ResponseEntity<ReviewReminderSettings> update(@AuthenticationPrincipal String userId,
                                                         @Valid @RequestBody ReviewReminderRequest request) {
        if (userId == null || !preferences.update(userId, request.enabled(), request.hour())) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        return get(userId);
    }
}
