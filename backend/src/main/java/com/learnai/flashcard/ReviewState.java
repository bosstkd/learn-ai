package com.learnai.flashcard;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * État de révision SM-2 d'une flashcard pour un apprenant (collection {@code flashcard_review_states}, {@code _id}
 * = {@link #key}) : écrit à la première révision ; une carte d'un cours validé sans état est NOUVELLE (due tout
 * de suite). {@code dueAt} : début du jour (fuseau {@code app.flashcards.day-zone}) où la carte redevient due ;
 * {@code reviews} : nombre de révisions (sert aussi de condition d'écriture : deux révisions simultanées de la même
 * carte ne s'additionnent pas).
 */
@Document(collection = "flashcard_review_states")
@CompoundIndex(name = "ix_flashcard_review_states_user_course", def = "{'userId': 1, 'courseId': 1}")
public record ReviewState(@Id String id, String userId, String cardId, String courseId, int repetitions,
                          int intervalDays, double easeFactor, Instant dueAt, Instant lastReviewedAt,
                          Rating lastRating, int reviews) {

    public static String key(String userId, String cardId) {
        return userId + "|" + cardId;
    }

    /** Valeurs SM-2 de cet état. */
    public Sm2.State sm2() {
        return new Sm2.State(repetitions, intervalDays, easeFactor);
    }

    /** La carte est-elle à réviser à l'instant {@code now} ? */
    public boolean isDue(Instant now) {
        return dueAt == null || !dueAt.isAfter(now);
    }
}
