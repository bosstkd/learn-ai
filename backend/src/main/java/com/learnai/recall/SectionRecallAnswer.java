package com.learnai.recall;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.PersistenceCreator;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Réponse d'un apprenant à une question de rappel de fin de section (story #56, collection
 * {@code section_recall_answers}, un document par réponse, jamais modifié) : historique qui choisit la prochaine
 * question de la section ({@link SectionRecallService#choose}) ; l'effet sur la répétition espacée est écrit dans
 * l'état SM-2 de la flashcard correspondante. {@code answer} = identifiant d'option ou texte tapé. {@code closedBook}
 * (story #125) : réponse donnée section masquée (contrôle serveur) ; null = réponse antérieure à la story #125.
 */
@Document(collection = "section_recall_answers")
@CompoundIndex(name = "ix_section_recall_answers_user_course_section", def = "{'userId': 1, 'courseId': 1, 'section': 1}")
public record SectionRecallAnswer(@Id String id, String userId, String courseId, int section, String questionId,
                                  String answer, boolean correct, Instant answeredAt, Boolean closedBook) {

    @PersistenceCreator
    public SectionRecallAnswer {
    }

    public SectionRecallAnswer(String id, String userId, String courseId, int section, String questionId,
                               String answer, boolean correct, Instant answeredAt) {
        this(id, userId, courseId, section, questionId, answer, correct, answeredAt, null);
    }
}
