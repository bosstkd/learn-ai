package com.learnai.progress;

import com.mongodb.client.model.Filters;
import com.mongodb.client.model.Projections;
import org.bson.Document;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;

/**
 * La conversion de l'ancien format de {@code course_progress} (champs {@code source} / {@code statusBeforePlacement},
 * migration {@code 005-progress-legacy-placement-format}) a été retirée du code : tous les environnements l'ont
 * exécutée. Si une base en contient encore (restauration d'une ancienne sauvegarde), le démarrage est refusé avec
 * un message explicite (après les migrations, ordre 4) au lieu de fausser la progression plus tard.
 * Une lecture limitée à un document par démarrage.
 */
@Component
@Order(4)
public class LegacyProgressFormatGuard implements ApplicationRunner {

    static final String COLLECTION = "course_progress";
    public static final String REMOVED_MIGRATION = "005-progress-legacy-placement-format";

    private final MongoTemplate mongo;

    public LegacyProgressFormatGuard(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    @Override
    public void run(ApplicationArguments args) {
        check();
    }

    /** @throws IllegalStateException si un document à l'ancien format subsiste */
    public void check() {
        Document legacy = mongo.getCollection(COLLECTION)
                .find(Filters.or(Filters.exists("source"), Filters.exists("statusBeforePlacement")))
                .projection(Projections.include("_id")).limit(1).first();
        if (legacy != null) {
            throw new IllegalStateException("course_progress contains a document in the format used before "
                    + "story #67 (fields source/statusBeforePlacement, id " + legacy.get("_id") + "). This release "
                    + "no longer converts it (data migration " + REMOVED_MIGRATION + " removed): start a release "
                    + "older than story #90 once to convert it, then this one.");
        }
    }
}
