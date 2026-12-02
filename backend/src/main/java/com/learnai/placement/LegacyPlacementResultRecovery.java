package com.learnai.placement;

import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;

/**
 * Résultats de positionnement au format antérieur au seuil de score réapparus APRÈS les migrations (restauration
 * partielle d'une très ancienne sauvegarde, journal {@code schema_migrations} conservé) : à chaque démarrage, après
 * {@code migration.DataMigrationRunner} (ordre 3), une requête indexable cherche de tels résultats ; s'il y en a,
 * les migrations idempotentes du positionnement sont rejouées dans l'ordre : conversion + étapes (002), version du
 * questionnaire (003), tolérance d'erreur (007). Aucune version antérieure de l'application n'est nécessaire.
 */
@Component
@Order(4)
public class LegacyPlacementResultRecovery implements ApplicationRunner {

    private static final Logger LOG = LoggerFactory.getLogger(LegacyPlacementResultRecovery.class);

    private final MongoTemplate mongo;
    private final PlacementResultStepIdMigration stepIds;
    private final PlacementResultVersionMigration versions;
    private final PlacementResultErrorToleranceMigration tolerance;

    public LegacyPlacementResultRecovery(MongoTemplate mongo, PlacementResultStepIdMigration stepIds,
                                         PlacementResultVersionMigration versions,
                                         PlacementResultErrorToleranceMigration tolerance) {
        this.mongo = mongo;
        this.stepIds = stepIds;
        this.versions = versions;
        this.tolerance = tolerance;
    }

    @Override
    public void run(ApplicationArguments args) {
        recover();
    }

    /** @return nombre de résultats au format antérieur trouvés (0 = rien rejoué) */
    public long recover() {
        long legacy = legacyResults();
        if (legacy == 0) {
            return 0;
        }
        LOG.warn("{} placement result(s) in the format used before the score threshold (restored backup?): "
                + "replaying the placement migrations {}.", legacy,
                List.of(stepIds.id(), versions.id(), tolerance.id()));
        int converted = stepIds.migrate();
        int versioned = versions.migrate();
        int reevaluated = tolerance.migrate();
        LOG.info("Legacy placement results: {} converted, {} versioned, {} re-evaluated.", converted, versioned,
                reevaluated);
        return legacy;
    }

    public long legacyResults() {
        return mongo.getCollection(mongo.getCollectionName(PlacementResult.class))
                .countDocuments(PlacementResultStepIdMigration.preThresholdFilter());
    }
}
