package com.learnai.exam;

import java.time.Instant;
import java.util.List;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Tentative d'examen conservée (collection {@code exam_attempts}, une par envoi corrigé, réussi ou non) : base de
 * l'historique des scores, des statistiques et de la répétition espacée ({@link ExamHistory}).
 * {@code missedQuestionIds} : questions ratées, reposées en premier à la tentative suivante.
 */
@Document(collection = "exam_attempts")
@CompoundIndex(name = "ix_exam_attempts_user_course_date", def = "{'userId': 1, 'courseId': 1, 'attemptedAt': -1}")
public record ExamAttempt(@Id String id, String userId, String courseId, Instant attemptedAt, int correct, int total,
                          int scorePercent, boolean passed, List<String> missedQuestionIds) {
}
