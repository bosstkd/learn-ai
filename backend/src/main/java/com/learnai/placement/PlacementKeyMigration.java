package com.learnai.placement;

import com.learnai.migration.DataMigration;
import com.learnai.roadmap.RoadmapService;
import com.mongodb.ErrorCategory;
import com.mongodb.MongoWriteException;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.ReplaceOptions;
import java.util.Date;
import java.util.Objects;
import java.util.regex.Pattern;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;

/**
 * Uniformise les clés de positionnement : les résultats ({@code placement_results}) et choix d'ignorer
 * ({@code placement_skips}) de la roadmap par défaut avaient pour {@code _id} l'identifiant de l'apprenant seul
 * (chaîne, ou ObjectId quand l'identifiant est hexadécimal) ; ils prennent la clé commune
 * {@link PlacementResult#key} = {@code userId|ai-engineer} et un {@code roadmapId} explicite.
 * <p>
 * Par document : copie sous la nouvelle clé (si un document existe déjà sous cette clé, le plus récent selon
 * {@code completedAt}/{@code skippedAt} est gardé), puis suppression de l'ancien conditionnée par sa date
 * (un ancien document modifié entre-temps est retraité au passage suivant). Idempotente ; si d'anciennes clés
 * réapparaissent (sauvegarde restaurée), {@link LegacyPlacementResultRecovery} la rejoue au démarrage ; si une
 * ancienne instance en écrit pendant un déploiement progressif, {@link PlacementKeySweep} la rejoue en cours de
 * fonctionnement.
 */
@Component
public class PlacementKeyMigration implements DataMigration {

    public static final String ID = "008-placement-uniform-keys";
    static final String RESULTS = "placement_results";
    static final String SKIPS = "placement_skips";

    private static final Logger LOG = LoggerFactory.getLogger(PlacementKeyMigration.class);
    private static final Pattern SEPARATOR = Pattern.compile(Pattern.quote(PlacementResult.KEY_SEPARATOR));

    private final MongoTemplate mongo;

    public PlacementKeyMigration(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public int migrate() {
        int changed = migrate(RESULTS, "completedAt") + migrate(SKIPS, "skippedAt");
        if (changed > 0) {
            LOG.info("Placement keys made uniform (userId|roadmapId) for {} document(s).", changed);
        }
        return changed;
    }

    /** Documents encore sous une ancienne clé (sans séparateur), toutes collections de positionnement confondues. */
    public long legacyKeys() {
        return mongo.getCollection(RESULTS).countDocuments(legacyKeyFilter())
                + mongo.getCollection(SKIPS).countDocuments(legacyKeyFilter());
    }

    /** Existe-t-il au moins un document sous une ancienne clé ? (lecture limitée à un document) */
    public boolean hasLegacyKeys() {
        return mongo.getCollection(RESULTS).find(legacyKeyFilter()).limit(1).first() != null
                || mongo.getCollection(SKIPS).find(legacyKeyFilter()).limit(1).first() != null;
    }

    /** {@code _id} sans séparateur : ancienne clé (chaîne ou ObjectId) de la roadmap par défaut. */
    static Bson legacyKeyFilter() {
        return Filters.not(Filters.regex("_id", SEPARATOR));
    }

    private int migrate(String collectionName, String dateField) {
        MongoCollection<Document> collection = mongo.getCollection(collectionName);
        int changed = 0;
        for (Document old : collection.find(legacyKeyFilter())) {
            Object oldId = old.get("_id");
            String userId = oldId instanceof ObjectId objectId ? objectId.toHexString() : String.valueOf(oldId);
            if (userId.contains(PlacementResult.KEY_SEPARATOR)) {
                continue; // clé déjà au nouveau format (filtre non appliqué par le serveur)
            }
            Document renamed = new Document(old);
            renamed.put("_id", PlacementResult.key(userId, RoadmapService.DEFAULT_ROADMAP_ID));
            if (renamed.get("roadmapId") == null && RESULTS.equals(collectionName)) {
                renamed.put("roadmapId", RoadmapService.DEFAULT_ROADMAP_ID);
            }
            copy(collection, renamed, dateField);
            Bson unchanged = old.get(dateField) == null
                    ? Filters.and(Filters.eq("_id", oldId), Filters.exists(dateField, false))
                    : Filters.and(Filters.eq("_id", oldId), Filters.eq(dateField, old.get(dateField)));
            if (collection.deleteOne(unchanged).getDeletedCount() > 0) {
                changed++;
            }
        }
        return changed;
    }

    /** Écrit le document sous sa nouvelle clé, sauf si un document plus récent y est déjà. */
    private static void copy(MongoCollection<Document> collection, Document renamed, String dateField) {
        try {
            collection.insertOne(renamed);
            return;
        } catch (MongoWriteException e) {
            if (e.getError().getCategory() != ErrorCategory.DUPLICATE_KEY) {
                throw e;
            }
        }
        Document current = collection.find(Filters.eq("_id", renamed.get("_id"))).first();
        if (current != null && !isOlder(current.get(dateField), renamed.get(dateField))) {
            return; // le document sous la nouvelle clé est au moins aussi récent : l'ancien est simplement retiré
        }
        Bson same = current == null ? Filters.eq("_id", renamed.get("_id"))
                : Filters.and(Filters.eq("_id", renamed.get("_id")), Filters.eq(dateField, current.get(dateField)));
        collection.replaceOne(same, renamed, new ReplaceOptions().upsert(current == null));
    }

    private static boolean isOlder(Object date, Object than) {
        if (!(than instanceof Date t)) {
            return false;
        }
        return !(date instanceof Date d) || d.before(t) && !Objects.equals(d, t);
    }
}
