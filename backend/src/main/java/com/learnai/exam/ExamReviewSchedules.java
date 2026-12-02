package com.learnai.exam;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

/**
 * Échéances de révision ({@link ExamReviewSchedule}) : écriture après chaque tentative, lecture filtrée côté
 * serveur pour la roadmap.
 * <p>
 * Pas de transaction : l'échéance est un état DÉRIVÉ des tentatives, recalculé entièrement à chaque écriture
 * (idempotent). L'écriture est conditionnelle ({@code lastAttemptAt} enregistré plus ancien ou absent) : deux
 * tentatives simultanées ne peuvent pas laisser l'échéance de la plus ancienne. Si l'écriture échoue après
 * l'enregistrement de la tentative, la tentative suivante la recalcule (ou la migration
 * {@link ExamReviewScheduleMigration} au démarrage sur une base ancienne).
 */
@Component
public class ExamReviewSchedules {

    private final MongoTemplate mongo;

    public ExamReviewSchedules(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    /**
     * Enregistre l'échéance calculée depuis {@code history} (toutes les tentatives de l'apprenant sur ce cours),
     * sauf si une échéance tirée d'une tentative plus récente (ou de la même) est déjà enregistrée.
     *
     * @return {@code true} si le document a été écrit
     */
    public boolean record(String userId, String courseId, ExamHistory history) {
        if (history.lastAttemptAt() == null) {
            return false;
        }
        ExamReviewSchedule schedule = ExamReviewSchedule.of(userId, courseId, history);
        Query olderOrAbsent = Query.query(Criteria.where("_id").is(schedule.id()).orOperator(
                Criteria.where("lastAttemptAt").is(null),
                Criteria.where("lastAttemptAt").lt(schedule.lastAttemptAt())));
        Update update = new Update()
                .set("userId", userId)
                .set("courseId", courseId)
                .set("reviewLevel", schedule.reviewLevel())
                .set("dueAt", schedule.dueAt())
                .set("lastScorePercent", schedule.lastScorePercent())
                .set("lastAttemptAt", schedule.lastAttemptAt())
                .set("attempts", schedule.attempts());
        try {
            mongo.upsert(olderOrAbsent, update, ExamReviewSchedule.class);
            return true;
        } catch (DuplicateKeyException e) {
            return false; // échéance déjà calculée depuis une tentative au moins aussi récente
        }
    }

    /**
     * Échéances dues ({@code dueAt <= now}) de l'apprenant parmi {@code courseIds}, de la plus ancienne à la plus
     * récente : une requête (index {@code ix_exam_review_schedules_user_due}), au plus un document par cours
     * demandé ; aucune si {@code courseIds} est vide.
     */
    public List<ExamReviewSchedule> due(String userId, Collection<String> courseIds, Instant now) {
        if (courseIds.isEmpty()) {
            return List.of();
        }
        Query query = Query.query(Criteria.where("userId").is(userId).and("dueAt").lte(now)
                .and("courseId").in(courseIds)).with(Sort.by("dueAt"));
        return mongo.find(query, ExamReviewSchedule.class);
    }
}
