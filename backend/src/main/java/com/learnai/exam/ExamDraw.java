package com.learnai.exam;

import java.time.Instant;
import java.util.List;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Questions tirées pour le dernier chargement de l'examen d'un cours par un apprenant (collection
 * {@code exam_draws}, {@code _id} = {@link #key(String, String)}, remplacé à chaque chargement) : l'envoi doit
 * répondre exactement à ces questions (pas de choix des questions par le client). Supprimé après une correction
 * enregistrée : un même tirage ne se corrige qu'une fois.
 */
@Document(collection = "exam_draws")
public record ExamDraw(@Id String id, String userId, String courseId, List<String> questionIds, Instant drawnAt) {

    public static String key(String userId, String courseId) {
        return userId + "|" + courseId;
    }
}
