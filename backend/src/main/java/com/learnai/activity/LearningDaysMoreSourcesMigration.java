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
 * Story #113 : l'historique reconstitué par la migration 012 était incomplet. Celle-ci :
 * <ol>
 *   <li>rejoue la reconstitution avec TOUTES les traces connues ({@link LearningDaysRebuild#ALL_SOURCES} : en plus,
 *   date de début de chaque cours et copies de secours des états de flashcards) : jours manquants ajoutés ;</li>
 *   <li>marque {@code rebuilt: true} les jours reconstitués par la 012 (dernière action avant son passage, date
 *   lue au journal {@code schema_migrations} ; maintenant si elle vient de passer) : le tableau de bord signale
 *   que l'activité jusqu'à ce jour peut être incomplète ({@link LearningStreak#rebuiltUntil}).</li>
 * </ol>
 * Idempotente (rejouée, elle ne change rien).
 */
@Component
public class LearningDaysMoreSourcesMigration implements DataMigration {

    public static final String ID = "013-learning-days-more-sources";

    private final MongoTemplate mongo;
    private final LearningDaysRebuild rebuild;
    private final Clock clock;

    public LearningDaysMoreSourcesMigration(MongoTemplate mongo, LearningDaysRebuild rebuild, Clock clock) {
        this.mongo = mongo;
        this.rebuild = rebuild;
        this.clock = clock;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public int migrate() {
        Instant cutoff = migration012AppliedAt();
        long marked = mongo.updateMulti(Query.query(Criteria.where("rebuilt").exists(false)
                        .and("lastAt").lt(cutoff)), new Update().set("rebuilt", true), LearningDay.class)
                .getModifiedCount();
        return rebuild.rebuild(LearningDaysRebuild.ALL_SOURCES, null) + (int) marked;
    }

    /** Passage de la migration 012 (journal brut), maintenant si elle n'y est pas encore inscrite. */
    Instant migration012AppliedAt() {
        Document entry = mongo.findOne(Query.query(Criteria.where("_id").is(LearningDaysMigration.ID)),
                Document.class, "schema_migrations");
        Object at = entry == null ? null : entry.get("appliedAt");
        return at instanceof Date date ? date.toInstant() : clock.instant();
    }
}
