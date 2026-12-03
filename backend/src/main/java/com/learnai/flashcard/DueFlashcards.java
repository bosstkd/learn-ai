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
     * chaque note (SM-2), affiché sur les boutons ; {@code repeat} : répétition du jour d'une carte notée AGAIN ou
     * HARD (story #94) : intervalles 0 (encore aujourd'hui) pour AGAIN/HARD, intervalle déjà programmé sinon.
     */
    public record CardView(String id, String courseId, String courseTitle, String front, String back,
                           String explanation, boolean isNew, StateView state, Map<Rating, Integer> nextIntervals,
                           boolean repeat) {

        static CardView of(FlashcardDeck.DueCard due, String courseTitle, Instant now) {
            return of(due.card(), due.state(), courseTitle, now);
        }

        static CardView of(Flashcard c, ReviewState s, String courseTitle, Instant now) {
            StateView state = s == null ? null
                    : new StateView(s.repetitions(), s.intervalDays(), s.easeFactor(), s.dueAt(), s.lastReviewedAt(),
                            s.lastRating());
            boolean repeat = s != null && s.isRepeat(now);
            Sm2.State sm2 = s == null ? Sm2.State.NEW : s.sm2();
            return new CardView(c.id(), c.courseId(), courseTitle, c.front(), c.back(), c.explanation(), s == null,
                    state, repeat ? Sm2.previewRepeatIntervals(sm2) : Sm2.previewIntervals(sm2), repeat);
        }
    }

    public record StateView(int repetitions, int intervalDays, double easeFactor, Instant dueAt,
                            Instant lastReviewedAt, Rating lastRating) {
    }
}
