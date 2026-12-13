package com.learnai.flashcard;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Story #138 : seuils du calibrage des séances de révision REVUS EN LIGNE par un administrateur (collection
 * {@code app_settings}, {@code _id} {@link #ID}). Prioritaires sur {@code REVIEW_TIMING_MIN_SESSIONS},
 * {@code REVIEW_TIMING_MIN_LEARNERS} et {@code REVIEW_TIMING_MAX_SECONDS_PER_CARD} ; supprimés => retour à la
 * configuration.
 */
@Document(collection = "app_settings")
public record ReviewTimingThresholdsSetting(@Id String id, int minSessions, int minLearners, int maxSecondsPerCard,
                                            String reviewedBy, Instant reviewedAt, int sessionsAtReview,
                                            int learnersAtReview, Double suggestedMaxAtReview) {

    public static final String ID = "review-timing-thresholds";

    ReviewTiming.Thresholds thresholds() {
        return new ReviewTiming.Thresholds(minSessions, minLearners, maxSecondsPerCard);
    }

    ReviewTiming.ThresholdsReview review() {
        return new ReviewTiming.ThresholdsReview(reviewedBy, reviewedAt, sessionsAtReview, learnersAtReview,
                suggestedMaxAtReview);
    }
}
