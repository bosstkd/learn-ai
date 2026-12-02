package com.learnai.progress;

import com.learnai.migration.DataMigration;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.Updates;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;

/**
 * Supprime l'ancien format de {@code course_progress} (avant la story #67), que le modèle {@link CourseProgress} ne
 * sait plus lire : un cours « validé par positionnement » y était écrit avec {@code source: "PLACEMENT"} et
 * {@code statusBeforePlacement} (statut antérieur). La validation par positionnement est déduite de
 * {@code placement_results}, qui liste déjà ces cours : le statut antérieur est rétabli (document supprimé s'il
 * n'y en avait pas), puis les champs {@code source} et {@code statusBeforePlacement} sont retirés de tous les
 * documents.
 * <p>
 * Travaille sur les documents BSON bruts (aucune dépendance au modèle). Idempotente, document par document (chaque
 * écriture est conditionnée par l'état lu) : une interruption est reprise au démarrage suivant. Remplace l'ancienne
 * migration {@code 001-progress-placement-source} (même conversion), dont l'entrée de journal reste sans effet.
 */
@Component
public class LegacyProgressFormatMigration implements DataMigration {

    public static final String ID = "005-progress-legacy-placement-format";

    static final String COLLECTION = "course_progress";
    static final String LEGACY_SOURCE = "PLACEMENT";

    private final MongoTemplate mongo;
    private final Clock clock;

    public LegacyProgressFormatMigration(MongoTemplate mongo, Clock clock) {
        this.mongo = mongo;
        this.clock = clock;
    }

    @Override
    public String id() {
        return ID;
    }

    /** @return nombre de documents convertis, supprimés ou nettoyés */
    @Override
    public int migrate() {
        MongoCollection<Document> collection = mongo.getCollection(COLLECTION);
        int changed = 0;
        List<Document> legacy = collection.find(Filters.eq("source", LEGACY_SOURCE)).into(new ArrayList<>());
        for (Document doc : legacy) {
            Bson same = Filters.and(Filters.eq("_id", doc.get("_id")), Filters.eq("source", LEGACY_SOURCE));
            Object before = doc.get("statusBeforePlacement");
            if (before == null) {
                changed += (int) collection.deleteOne(same).getDeletedCount();
            } else {
                changed += (int) collection.updateOne(same, Updates.combine(
                        Updates.set("status", before),
                        Updates.set("updatedAt", Date.from(clock.instant())),
                        Updates.unset("source"),
                        Updates.unset("statusBeforePlacement"))).getModifiedCount();
            }
        }
        // Documents du format courant qui portent encore les champs (source=LEARNING écrit jusqu'ici).
        changed += (int) collection.updateMany(
                Filters.and(Filters.ne("source", LEGACY_SOURCE),
                        Filters.or(Filters.exists("source"), Filters.exists("statusBeforePlacement"))),
                Updates.combine(Updates.unset("source"), Updates.unset("statusBeforePlacement"))).getModifiedCount();
        return changed;
    }

    /** Documents encore à l'ancien format (diagnostic et tests). */
    public long remainingLegacyDocuments() {
        return mongo.getCollection(COLLECTION).countDocuments(
                Filters.or(Filters.exists("source"), Filters.exists("statusBeforePlacement")));
    }
}
