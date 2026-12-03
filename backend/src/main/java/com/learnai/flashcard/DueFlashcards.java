package com.learnai.flashcard;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Session de révision du jour ({@code GET /api/reviews/due}) : {@code dueCount} cartes dues (dont {@code newCount}
 * jamais révisées) des {@code validatedCourses} cours validés de la roadmap {@code roadmapId}. Plafond journalier :
 * au plus {@code newPerDay} nouvelles cartes par jour (toutes roadmaps) ; {@code newLaterCount} nouvelles cartes
 * attendent les jours suivants.
 */
public record DueFlashcards(String roadmapId, int dueCount, int newCount, int validatedCourses,
                            List<CardView> cards, int newLaterCount, int newPerDay) {

    /**
     * Carte à réviser. {@code state} : null si nouvelle ; {@code nextIntervals} : intervalle (jours) qu'attribuerait
     * chaque note (SM-2), affiché sur les boutons.
     */
    public record CardView(String id, String courseId, String courseTitle, String front, String back,
                           String explanation, boolean isNew, StateView state, Map<Rating, Integer> nextIntervals) {

        static CardView of(FlashcardDeck.DueCard due, String courseTitle) {
            Flashcard c = due.card();
            ReviewState s = due.state();
            StateView state = s == null ? null
                    : new StateView(s.repetitions(), s.intervalDays(), s.easeFactor(), s.dueAt(), s.lastReviewedAt(),
                            s.lastRating());
            return new CardView(c.id(), c.courseId(), courseTitle, c.front(), c.back(), c.explanation(), s == null,
                    state, Sm2.previewIntervals(s == null ? Sm2.State.NEW : s.sm2()));
        }
    }

    public record StateView(int repetitions, int intervalDays, double easeFactor, Instant dueAt,
                            Instant lastReviewedAt, Rating lastRating) {
    }
}
