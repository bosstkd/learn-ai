package com.learnai.flashcard;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Flashcard d'un cours (collection {@code flashcards}), tirée d'une question de la banque d'examen du cours
 * ({@link FlashcardSeeder}) : contenu en anglais déjà relu (registre des relectures). {@code front} = question
 * (rappel actif, sans les options) ; {@code back} = bonne réponse ; {@code explanation} = rappel de la notion.
 * {@code id} = {@link #idOf} ({@code courseId:questionId}, stable tant que la question garde son identifiant) ;
 * {@code position} = ordre de la question dans la banque.
 * <p>
 * Cartes RÉDIGÉES (fichiers {@code flashcards/<courseId>.json}, {@link AuthoredFlashcards}) : {@code questionId}
 * null, {@code id} = {@link #authoredIdOf} ({@code courseId:card-<id>}, indépendant des questions d'examen),
 * {@code position} après les questions de l'examen.
 */
@Document(collection = "flashcards")
public record Flashcard(@Id String id, @Indexed(name = "ix_flashcards_course") String courseId, String questionId,
                        int position, String front, String back, String explanation) {

    /** Préfixe des cartes rédigées : jamais confondues avec une question d'examen. */
    public static final String AUTHORED_PREFIX = "card-";

    public static String idOf(String courseId, String questionId) {
        return courseId + ":" + questionId;
    }

    public static String authoredIdOf(String courseId, String cardId) {
        return idOf(courseId, AUTHORED_PREFIX + cardId);
    }

    /** Carte rédigée (et non tirée d'une question d'examen) ? */
    public boolean authored() {
        return questionId == null;
    }
}
