package com.learnai.quiz;

import java.time.Instant;
import java.util.List;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Story #163 : dernières réponses d'un apprenant au quiz de révision mixte pour UN cours (collection
 * {@code review_quiz_scores}, {@code _id} = {@code userId|courseId}). {@code recent} = résultats (juste/faux) des
 * {@link ReviewQuizScores#RECENT_ANSWERS} dernières réponses, de la plus ancienne à la plus récente. Sert seulement à
 * la pondération du tirage ({@link ReviewQuizPlan#weightingScore}) : ne valide rien, ne touche ni examen ni SM-2.
 */
@Document(collection = ReviewQuizScores.COLLECTION)
public record ReviewQuizScore(@Id String id, String userId, String courseId, List<Boolean> recent,
                              Instant updatedAt) {

    public static String key(String userId, String courseId) {
        return userId + "|" + courseId;
    }

    public int answered() {
        return recent == null ? 0 : recent.size();
    }

    public int correct() {
        return recent == null ? 0 : (int) recent.stream().filter(Boolean.TRUE::equals).count();
    }
}
