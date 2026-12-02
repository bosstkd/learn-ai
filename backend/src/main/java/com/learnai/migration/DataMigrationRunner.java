package com.learnai.migration;

import com.mongodb.ErrorCategory;
import com.mongodb.MongoWriteException;
import java.time.Clock;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;

/**
 * Exécute au démarrage, dans l'ordre de leurs identifiants, les {@link DataMigration} pas encore inscrites au
 * journal {@code schema_migrations} ({@code {_id: id, appliedAt, changed}}), puis les y inscrit : chaque
 * migration ne parcourt ses données qu'une fois par base. Après la roadmap et les cours (ordre 1, 2), avant
 * l'enregistrement du questionnaire (5). Pendant ce temps l'API répond 503 (fenêtre de démarrage fermée par
 * {@code web.StartupGateFilter}). Une migration en échec arrête le démarrage (message explicite).
 */
@Component
@Order(3)
public class DataMigrationRunner implements ApplicationRunner {

    public static final String COLLECTION = "schema_migrations";

    private static final Logger LOG = LoggerFactory.getLogger(DataMigrationRunner.class);

    private final MongoTemplate mongo;
    private final List<DataMigration> migrations;
    private final Clock clock;

    public DataMigrationRunner(MongoTemplate mongo, List<DataMigration> migrations, Clock clock) {
        this.mongo = mongo;
        this.migrations = migrations.stream().sorted(Comparator.comparing(DataMigration::id)).toList();
        this.clock = clock;
        if (this.migrations.stream().map(DataMigration::id).distinct().count() != this.migrations.size()) {
            throw new IllegalStateException("Duplicate data migration id: " + this.migrations);
        }
    }

    @Override
    public void run(ApplicationArguments args) {
        runPending();
    }

    /** Exécute les migrations absentes du journal ; @return identifiants exécutés */
    public List<String> runPending() {
        Set<String> done = applied();
        List<String> executed = new java.util.ArrayList<>();
        for (DataMigration migration : migrations) {
            if (done.contains(migration.id())) {
                continue;
            }
            int changed = migration.migrate();
            try {
                mongo.getCollection(COLLECTION).insertOne(new Document("_id", migration.id())
                        .append("appliedAt", java.util.Date.from(clock.instant())).append("changed", changed));
            } catch (MongoWriteException e) {
                if (e.getError().getCategory() != ErrorCategory.DUPLICATE_KEY) {
                    throw e;
                }
                // Autre instance plus rapide : même migration idempotente, déjà inscrite.
            }
            LOG.info("Data migration {} applied ({} document(s) changed).", migration.id(), changed);
            executed.add(migration.id());
        }
        return executed;
    }

    /** Identifiants inscrits au journal de cette base. */
    public Set<String> applied() {
        return mongo.getCollection(COLLECTION).find().map(d -> String.valueOf(d.get("_id")))
                .into(new java.util.ArrayList<>()).stream().collect(Collectors.toSet());
    }

    /** Migrations connues du code, dans l'ordre d'exécution. */
    public List<String> known() {
        return migrations.stream().map(DataMigration::id).toList();
    }
}
