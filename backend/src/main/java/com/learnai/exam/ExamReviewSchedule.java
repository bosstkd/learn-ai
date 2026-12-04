package com.learnai.exam;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Échéance de révision d'un apprenant pour l'examen d'un cours (collection {@code exam_review_schedules}, un
 * document par couple apprenant+cours, {@code _id} = {@link #key}) : résumé de {@link ExamHistory} recalculé à
 * chaque tentative ({@link ExamReviewSchedules#record}). La roadmap ne lit que les échéances dues des cours validés
 * ({@link ExamReviews}), sans relire les tentatives.
 * {@code dueAt} : prochaine révision ({@code null} = jamais réussi, aucune révision) ; {@code lastAttemptAt} :
 * date de la dernière tentative prise en compte (une écriture plus ancienne n'écrase jamais une plus récente).
 */
@Document(collection = "exam_review_schedules")
@CompoundIndex(name = "ix_exam_review_schedules_user_due", def = "{'userId': 1, 'dueAt': 1}")
public record ExamReviewSchedule(@Id String id, String userId, String courseId, int reviewLevel, Instant dueAt,
                                 Integer lastScorePercent, Instant lastAttemptAt, int attempts) {

    public static String key(String userId, String courseId) {
        return userId + "|" + courseId;
    }

    /** Échéance tirée de l'historique des tentatives (calcul pur). */
    static ExamReviewSchedule of(String userId, String courseId, ExamHistory history) {
        return new ExamReviewSchedule(key(userId, courseId), userId, courseId, history.reviewLevel(),
                history.nextReviewAt(), history.lastScorePercent(), history.lastAttemptAt(), history.attempts());
    }
}
