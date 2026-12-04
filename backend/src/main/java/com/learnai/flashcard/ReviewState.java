package com.learnai.flashcard;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.PersistenceCreator;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * État de révision SM-2 d'une flashcard pour un apprenant (collection {@code flashcard_review_states}, {@code _id}
 * = {@link #key}) : écrit à la première révision ; une carte d'un cours validé sans état est NOUVELLE (due tout
 * de suite). {@code dueAt} : début du jour (fuseau {@code app.flashcards.day-zone}) où la carte redevient due ;
 * {@code reviews} : nombre de révisions (sert aussi de condition d'écriture : deux révisions simultanées de la même
 * carte ne s'additionnent pas). {@code introducedAt} : date de la PREMIÈRE révision (carte nouvelle introduite),
 * compte pour le plafond de nouvelles cartes par jour ({@code app.flashcards.new-per-day}) ; null pour un état
 * antérieur à ce plafond (constructeur 11 arguments). {@code repeatUntil} (story #94) : carte notée AGAIN ou HARD à
 * répéter dans la séance du jour ({@link Sm2#repeatToday}) jusqu'à cet instant (minuit suivant, fuseau de
 * l'apprenant) ; null = aucune répétition en attente (constructeurs 11 et 12 arguments).
 */
@Document(collection = "flashcard_review_states")
@CompoundIndexes({
        @CompoundIndex(name = "ix_flashcard_review_states_user_course", def = "{'userId': 1, 'courseId': 1}"),
        @CompoundIndex(name = "ix_flashcard_review_states_user_introduced", def = "{'userId': 1, 'introducedAt': 1}"),
        @CompoundIndex(name = "ix_flashcard_review_states_card", def = "{'cardId': 1}")
})
public record ReviewState(@Id String id, String userId, String cardId, String courseId, int repetitions,
                          int intervalDays, double easeFactor, Instant dueAt, Instant lastReviewedAt,
                          Rating lastRating, int reviews, Instant introducedAt, Instant repeatUntil) {

    @PersistenceCreator
    public ReviewState {
    }

    public ReviewState(String id, String userId, String cardId, String courseId, int repetitions, int intervalDays,
                       double easeFactor, Instant dueAt, Instant lastReviewedAt, Rating lastRating, int reviews,
                       Instant introducedAt) {
        this(id, userId, cardId, courseId, repetitions, intervalDays, easeFactor, dueAt, lastReviewedAt, lastRating,
                reviews, introducedAt, null);
    }

    public ReviewState(String id, String userId, String cardId, String courseId, int repetitions, int intervalDays,
                       double easeFactor, Instant dueAt, Instant lastReviewedAt, Rating lastRating, int reviews) {
        this(id, userId, cardId, courseId, repetitions, intervalDays, easeFactor, dueAt, lastReviewedAt, lastRating,
                reviews, null);
    }

    public static String key(String userId, String cardId) {
        return userId + "|" + cardId;
    }

    /** Valeurs SM-2 de cet état. */
    public Sm2.State sm2() {
        return new Sm2.State(repetitions, intervalDays, easeFactor);
    }

    /** La carte est-elle à réviser à l'instant {@code now} (échéance atteinte ou répétition du jour) ? */
    public boolean isDue(Instant now) {
        return isScheduledDue(now) || isRepeat(now);
    }

    /** Échéance SM-2 atteinte. */
    public boolean isScheduledDue(Instant now) {
        return dueAt == null || !dueAt.isAfter(now);
    }

    /** Répétition du jour même en attente (et échéance pas encore atteinte). */
    public boolean isRepeat(Instant now) {
        return repeatUntil != null && now.isBefore(repeatUntil) && !isScheduledDue(now);
    }
}
