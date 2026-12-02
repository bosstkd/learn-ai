package com.learnai.placement;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.Updates;
import java.util.ArrayList;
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
 * Convertit au démarrage les résultats {@code placement_results} enregistrés avant le seuil de score :
 * {@code mastery = PARTIAL} devient {@code NONE} (un thème partiellement connu ne validait pas son module,
 * {@code placementCourses} reste inchangé), {@code scorePercent} absent est calculé
 * ({@link PlacementRules#scorePercent}) et l'ancien champ {@code selfLevel} est retiré.
 * Travaille sur les documents bruts (le modèle Java ne sait plus lire l'ancien format). Idempotente ; chaque
 * document est mis à jour en une seule écriture, conditionnée par son {@code completedAt} : un résultat
 * remplacé entre-temps par un nouveau passage n'est pas écrasé.
 */
@Component
@Order(4)
public class LegacyPlacementResultMigration implements ApplicationRunner {

    static final String LEGACY_PARTIAL = "PARTIAL";
    static final String LEGACY_SELF_LEVEL = "selfLevel";

    private static final Logger log = LoggerFactory.getLogger(LegacyPlacementResultMigration.class);

    private final MongoTemplate mongoTemplate;

    public LegacyPlacementResultMigration(MongoTemplate mongoTemplate) {
        this.mongoTemplate = mongoTemplate;
    }

    @Override
    public void run(ApplicationArguments args) {
        int converted = migrate();
        if (converted > 0) {
            log.info("Converted {} legacy placement result(s).", converted);
        }
    }

    /** @return nombre de résultats convertis */
    public int migrate() {
        MongoCollection<Document> results = mongoTemplate.getCollection(
                mongoTemplate.getCollectionName(PlacementResult.class));
        int converted = 0;
        for (Document result : results.find()) {
            List<Document> domains = result.getList("domains", Document.class);
            if (domains == null || domains.stream().noneMatch(LegacyPlacementResultMigration::isLegacy)) {
                continue;
            }
            List<Document> upgraded = new ArrayList<>(domains.size());
            for (Document d : domains) {
                upgraded.add(upgrade(d));
            }
            Bson unchanged = Filters.and(Filters.eq("_id", result.get("_id")),
                    Filters.eq("completedAt", result.get("completedAt")));
            if (results.updateOne(unchanged, Updates.set("domains", upgraded)).getModifiedCount() > 0) {
                converted++;
            }
        }
        return converted;
    }

    static boolean isLegacy(Document domain) {
        return LEGACY_PARTIAL.equals(domain.get("mastery"))
                || !(domain.get("scorePercent") instanceof Number)
                || domain.containsKey(LEGACY_SELF_LEVEL);
    }

    /** Copie du thème au format courant (le document reçu n'est pas modifié). */
    static Document upgrade(Document domain) {
        Document d = new Document(domain);
        d.remove(LEGACY_SELF_LEVEL);
        if (LEGACY_PARTIAL.equals(d.get("mastery"))) {
            d.put("mastery", Mastery.NONE.name());
        }
        if (!(d.get("scorePercent") instanceof Number)) {
            d.put("scorePercent", PlacementRules.scorePercent(intValue(d.get("correctAnswers")),
                    intValue(d.get("knowledgeQuestions"))));
        }
        return d;
    }

    private static int intValue(Object value) {
        return value instanceof Number n ? n.intValue() : 0;
    }
}
