package com.learnai.flashcard;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Story #30 : flashcard RÉDIGÉE dans l'administration (collection {@code online_flashcards}), en plus des cartes
 * tirées de l'examen et des fichiers {@code flashcards/<courseId>.json}. {@code id} = {@code courseId:cardId} ;
 * la carte servie ({@code flashcards}) a l'identifiant {@link Flashcard#onlineIdOf}. Story #131 : variantes
 * françaises {@code frontFr}/{@code backFr}/{@code explanationFr} facultatives (absentes = anglais servi).
 */
@Document(collection = "online_flashcards")
public record OnlineFlashcard(@Id String id, @Indexed(name = "ix_online_flashcards_course") String courseId,
                              String cardId, String front, String back, String explanation, Instant createdAt,
                              Instant updatedAt, String frontFr, String backFr, String explanationFr) {

    @org.springframework.data.annotation.PersistenceCreator
    public OnlineFlashcard {
    }

    /** Carte sans variante française (story #131 : constructeur d'avant). */
    public OnlineFlashcard(String id, String courseId, String cardId, String front, String back, String explanation,
                           Instant createdAt, Instant updatedAt) {
        this(id, courseId, cardId, front, back, explanation, createdAt, updatedAt, null, null, null);
    }

    public static String idOf(String courseId, String cardId) {
        return courseId + ":" + cardId;
    }
}
