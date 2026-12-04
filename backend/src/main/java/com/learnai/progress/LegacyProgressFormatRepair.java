package com.learnai.progress;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.IndexOptions;
import com.mongodb.client.model.Indexes;
import com.mongodb.client.model.Projections;
import com.mongodb.client.model.Updates;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;

/**
 * Ancien format de {@code course_progress} (avant la story #67 : champs {@code source} / {@code statusBeforePlacement},
 * cours « validé par positionnement » écrit dans la progression). Story #96 : au lieu de REFUSER le démarrage (qui
 * obligeait à lancer une version antérieure à la story #90 après la restauration d'une ancienne sauvegarde), la
 * conversion est faite ici, à chaque démarrage, si et seulement si un tel document existe : le statut antérieur est
 * rétabli (document supprimé s'il n'y en avait pas ; la validation par positionnement est déduite de
 * {@code placement_results}) puis les deux champs sont retirés. Plus aucune date de retrait à surveiller : restaurer
 * une sauvegarde de n'importe quel âge fonctionne.
 * <p>
 * Coût (story #91) : deux index épars {@link #SOURCE_INDEX} / {@link #STATUS_BEFORE_PLACEMENT_INDEX} sur des champs
 * que le code n'écrit plus, donc vides et sans coût d'écriture ; chaque contrôle {@code $exists} parcourt l'index
 * (IXSCAN, vérifié sur vrai MongoDB par {@code RealMongoIntegrationTest}), jamais la collection. Conversion sur
 * documents bruts, chaque écriture conditionnée par l'état lu (idempotente, plusieurs instances possibles).
 */
@Component
@Order(4)
public class LegacyProgressFormatRepair implements ApplicationRunner {

    static final String COLLECTION = "course_progress";
    static final String LEGACY_SOURCE = "PLACEMENT";
    public static final String SOURCE_INDEX = "ix_progress_legacy_source";
    public static final String STATUS_BEFORE_PLACEMENT_INDEX = "ix_progress_legacy_status_before_placement";

    private static final Logger LOG = LoggerFactory.getLogger(LegacyProgressFormatRepair.class);

    private final MongoTemplate mongo;
    private final Clock clock;

    public LegacyProgressFormatRepair(MongoTemplate mongo, Clock clock) {
        this.mongo = mongo;
        this.clock = clock;
    }

    @Override
    public void run(ApplicationArguments args) {
        repair();
    }

    /** Filtres contrôlés, un par index épars (un seul champ chacun : utilisables par l'index). */
    public static List<Bson> legacyFilters() {
        return List.of(Filters.exists("source"), Filters.exists("statusBeforePlacement"));
    }

    /** Un document à l'ancien format subsiste-t-il ? (lecture indexée, au plus un document par index) */
    public boolean hasLegacyDocuments() {
        MongoCollection<Document> progress = ensureIndexes();
        for (Bson filter : legacyFilters()) {
            if (progress.find(filter).projection(Projections.include("_id")).limit(1).first() != null) {
                return true;
            }
        }
        return false;
    }

    /** @return nombre de documents convertis, supprimés ou nettoyés (0 dans le cas courant : 2 lectures indexées) */
    public int repair() {
        if (!hasLegacyDocuments()) {
            return 0;
        }
        MongoCollection<Document> progress = mongo.getCollection(COLLECTION);
        int changed = 0;
        for (Document doc : progress.find(Filters.eq("source", LEGACY_SOURCE)).into(new ArrayList<>())) {
            Bson same = Filters.and(Filters.eq("_id", doc.get("_id")), Filters.eq("source", LEGACY_SOURCE));
            Object before = doc.get("statusBeforePlacement");
            if (before == null) {
                changed += (int) progress.deleteOne(same).getDeletedCount();
            } else {
                changed += (int) progress.updateOne(same, Updates.combine(
                        Updates.set("status", before),
                        Updates.set("updatedAt", Date.from(clock.instant())),
                        Updates.unset("source"),
                        Updates.unset("statusBeforePlacement"))).getModifiedCount();
            }
        }
        changed += (int) progress.updateMany(
                Filters.and(Filters.ne("source", LEGACY_SOURCE),
                        Filters.or(Filters.exists("source"), Filters.exists("statusBeforePlacement"))),
                Updates.combine(Updates.unset("source"), Updates.unset("statusBeforePlacement"))).getModifiedCount();
        LOG.warn("course_progress contained {} document(s) in the format used before story #67 (restored backup?): "
                + "converted.", changed);
        return changed;
    }

    private MongoCollection<Document> ensureIndexes() {
        MongoCollection<Document> progress = mongo.getCollection(COLLECTION);
        progress.createIndex(Indexes.ascending("source"), new IndexOptions().name(SOURCE_INDEX).sparse(true));
        progress.createIndex(Indexes.ascending("statusBeforePlacement"),
                new IndexOptions().name(STATUS_BEFORE_PLACEMENT_INDEX).sparse(true));
        return progress;
    }
}
