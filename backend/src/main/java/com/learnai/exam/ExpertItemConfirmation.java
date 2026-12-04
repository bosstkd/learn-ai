package com.learnai.exam;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Confirmation d'un élément de relecture (affirmation vrai/faux ou lien question -> section) donnée par un expert
 * depuis l'écran « Admin » (story #103, collection {@code expert_item_confirmations}). {@code _id} = {@link #idOf}
 * ({@code kind:courseId:questionId}) ; {@code sha256} = empreinte de l'élément confirmé ({@code CourseReviews.itemSha256},
 * même calcul que {@code course-review.py}) : une confirmation d'un contenu modifié depuis ne vaut plus.
 * Elle n'a d'effet qu'une fois reportée dans le registre de relecture ({@code course-review.py confirm --sheet} avec la
 * fiche téléchargée), qui reste la seule source pour les tests et les contrôles de diffusion.
 */
@Document(collection = "expert_item_confirmations")
public record ExpertItemConfirmation(@Id String id, String kind, String courseId, String questionId, String sha256,
                                     String reviewer, Instant confirmedAt) {

    public static String idOf(String kind, String courseId, String questionId) {
        return kind + ":" + courseId + ":" + questionId;
    }
}
