package com.learnai.progress;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.IndexOptions;
import com.mongodb.client.model.Indexes;
import com.mongodb.client.model.Projections;
import java.util.List;
import org.bson.Document;
import org.bson.conversions.Bson;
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
 * <p>
 * Lecture INDEXÉE (story #91) : deux index épars {@link #SOURCE_INDEX} / {@link #STATUS_BEFORE_PLACEMENT_INDEX}
 * sur des champs que le code n'écrit plus, donc vides et sans coût d'écriture ; chaque contrôle {@code $exists}
 * parcourt l'index (IXSCAN, vérifié sur vrai MongoDB par {@code RealMongoIntegrationTest}), jamais la collection.
 * Leur création (idempotente) ne parcourt la collection qu'une fois, au premier démarrage qui les ajoute.
 */
@Component
@Order(4)
public class LegacyProgressFormatGuard implements ApplicationRunner {

    static final String COLLECTION = "course_progress";
    public static final String REMOVED_MIGRATION = "005-progress-legacy-placement-format";
    public static final String SOURCE_INDEX = "ix_progress_legacy_source";
    public static final String STATUS_BEFORE_PLACEMENT_INDEX = "ix_progress_legacy_status_before_placement";

    private final MongoTemplate mongo;

    public LegacyProgressFormatGuard(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    @Override
    public void run(ApplicationArguments args) {
        check();
    }

    /** Filtres contrôlés, un par index épars (un seul champ chacun : utilisables par l'index). */
    public static List<Bson> legacyFilters() {
        return List.of(Filters.exists("source"), Filters.exists("statusBeforePlacement"));
    }

    /** @throws IllegalStateException si un document à l'ancien format subsiste */
    public void check() {
        MongoCollection<Document> progress = mongo.getCollection(COLLECTION);
        progress.createIndex(Indexes.ascending("source"), new IndexOptions().name(SOURCE_INDEX).sparse(true));
        progress.createIndex(Indexes.ascending("statusBeforePlacement"),
                new IndexOptions().name(STATUS_BEFORE_PLACEMENT_INDEX).sparse(true));
        for (Bson filter : legacyFilters()) {
            Document legacy = progress.find(filter).projection(Projections.include("_id")).limit(1).first();
            if (legacy != null) {
                throw legacyFound(legacy);
            }
        }
    }

    private static IllegalStateException legacyFound(Document legacy) {
        return new IllegalStateException("course_progress contains a document in the format used before "
                + "story #67 (fields source/statusBeforePlacement, id " + legacy.get("_id") + "). This release "
                + "no longer converts it (data migration " + REMOVED_MIGRATION + " removed): start a release "
                + "older than story #90 once to convert it, then this one.");
    }
}
