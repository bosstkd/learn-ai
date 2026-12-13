package com.learnai.support;

import com.learnai.activity.StudySource;
import com.learnai.activity.StudyTimeEntry;
import java.time.Instant;
import java.time.LocalDate;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

/**
 * Story #161 : temps de lecture ACTIF crédité sur une section (comme {@code POST /api/progress/{c}/time}, sans
 * l'horloge de l'apprenant) : une fin de section n'est terminée qu'avec assez de temps de lecture.
 */
public final class ReadingTime {

    /** Assez pour toute section ({@code ReadingCompletion.MAX_SECONDS}). */
    public static final long ENOUGH = 120;

    private ReadingTime() {
    }

    public static void credit(MongoTemplate mongo, String userId, String courseId, int section, long seconds) {
        String day = LocalDate.now().toString();
        String id = StudyTimeEntry.key(userId, day, StudySource.READING, courseId, section);
        mongo.upsert(Query.query(Criteria.where("_id").is(id)), new Update().inc("seconds", seconds)
                .set("updatedAt", Instant.now()).setOnInsert("userId", userId).setOnInsert("day", day)
                .setOnInsert("source", StudySource.READING).setOnInsert("courseId", courseId)
                .setOnInsert("section", section), StudyTimeEntry.class);
    }

    public static void enough(MongoTemplate mongo, String userId, String courseId, int section) {
        credit(mongo, userId, courseId, section, ENOUGH);
    }
}
