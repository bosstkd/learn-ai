package com.learnai.activity;

import com.learnai.migration.DataMigration;
import java.time.Clock;
import java.time.Instant;
import java.util.Date;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

/**
 * Story #62 : la série ne compte plus que les jours où l'apprenant a révisé ou TERMINÉ une section
 * ({@link LearningStreak#STREAK_KINDS}). Avant cette story, une première lecture et un simple réaffichage étaient
 * notés tous deux {@link ActivityKind#SECTION_READ} : impossible de les distinguer. Pour ne casser aucune série en
 * cours, chaque jour ANTÉRIEUR au passage de la migration qui contient {@code SECTION_READ} reçoit
 * {@link ActivityKind#SECTION_COMPLETED} (il comptait déjà). Idempotente : rejouée, elle ne touche que les jours
 * d'avant son premier passage (date lue au journal {@code schema_migrations}).
 */
@Component
public class StreakSectionCompletionsMigration implements DataMigration {

    public static final String ID = "015-streak-section-completions";

    private final MongoTemplate mongo;
    private final Clock clock;

    public StreakSectionCompletionsMigration(MongoTemplate mongo, Clock clock) {
        this.mongo = mongo;
        this.clock = clock;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public int migrate() {
        Query query = Query.query(Criteria.where("kinds").is(ActivityKind.SECTION_READ.name())
                .andOperator(Criteria.where("kinds").ne(ActivityKind.SECTION_COMPLETED.name()),
                        Criteria.where("firstAt").lt(appliedAt())));
        return (int) mongo.updateMulti(query,
                new Update().addToSet("kinds", ActivityKind.SECTION_COMPLETED.name()), LearningDay.COLLECTION)
                .getModifiedCount();
    }

    /** Premier passage (journal brut), maintenant s'il n'est pas encore inscrit. */
    Instant appliedAt() {
        Document entry = mongo.findOne(Query.query(Criteria.where("_id").is(ID)), Document.class,
                "schema_migrations");
        Object at = entry == null ? null : entry.get("appliedAt");
        return at instanceof Date date ? date.toInstant() : clock.instant();
    }
}
