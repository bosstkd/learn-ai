package com.learnai.exercise;

import com.learnai.migration.DataMigration;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;

/**
 * Story #249 : migration {@code 017-exercise-hidden-tests} : chaque exercice livré reçoit son document de tests
 * cachés avec une liste VIDE (upsert {@code $setOnInsert} : un document existant n'est jamais écrasé) ; un document
 * existant sans champ {@code hiddenTests} le reçoit vide. Idempotente (rejouée : 0 document).
 */
@Component
public class ExerciseHiddenTestsMigration implements DataMigration {

    public static final String ID = "017-exercise-hidden-tests";

    private final MongoTemplate mongo;
    private final CodeExerciseCatalog catalog;

    public ExerciseHiddenTestsMigration(MongoTemplate mongo, CodeExerciseCatalog catalog) {
        this.mongo = mongo;
        this.catalog = catalog;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public int migrate() {
        var collection = mongo.getCollection(ExerciseHiddenTests.COLLECTION);
        int changed = (int) collection.updateMany(new Document("hiddenTests", new Document("$exists", false)),
                new Document("$set", new Document("hiddenTests", java.util.List.of()))).getModifiedCount();
        for (CodeExercise exercise : catalog.all()) {
            var result = collection.updateOne(new Document("_id", exercise.courseId()),
                    new Document("$setOnInsert", new Document("exerciseId", exercise.id())
                            .append("hiddenTests", java.util.List.of())),
                    new com.mongodb.client.model.UpdateOptions().upsert(true));
            if (result.getUpsertedId() != null) {
                changed++;
            }
        }
        return changed;
    }
}
