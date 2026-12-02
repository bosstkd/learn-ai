package com.learnai.placement;

import com.learnai.migration.DataMigration;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.Updates;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;

/**
 * Complète le {@code stepId} (module concerné) des thèmes des résultats {@code placement_results} enregistrés
 * sans lui (résultats antérieurs au seuil de score) : il est lu dans la version du questionnaire passée
 * ({@link PlacementQuestionnaireRegistry#definition}), à défaut dans le questionnaire courant ; un thème
 * inconnu de ce questionnaire est laissé tel quel. Une écriture par document, conditionnée par son
 * {@code completedAt} (un résultat remplacé entre-temps n'est pas écrasé). Exécutée une fois par base.
 * <p>
 * L'ancienne conversion du format antérieur au seuil (PARTIAL, {@code scorePercent} absent, {@code selfLevel})
 * a été retirée : tous les environnements l'ont exécutée. Si une base en contient encore (restauration d'une
 * ancienne sauvegarde), le démarrage est refusé avec un message explicite au lieu de répondre 500 plus tard.
 */
@Component
public class PlacementResultStepIdMigration implements DataMigration {

    public static final String ID = "002-placement-result-step-ids";
    static final String STEP_ID = "stepId";

    private static final Logger LOG = LoggerFactory.getLogger(PlacementResultStepIdMigration.class);

    private final MongoTemplate mongoTemplate;
    private final PlacementQuestionnaires questionnaires;
    private final PlacementQuestionnaireRegistry versions;

    public PlacementResultStepIdMigration(MongoTemplate mongoTemplate, PlacementQuestionnaires questionnaires,
                                          PlacementQuestionnaireRegistry versions) {
        this.mongoTemplate = mongoTemplate;
        this.questionnaires = questionnaires;
        this.versions = versions;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public int migrate() {
        MongoCollection<Document> results = mongoTemplate.getCollection(
                mongoTemplate.getCollectionName(PlacementResult.class));
        Map<String, Map<String, String>> stepsByVersion = new HashMap<>();
        int changed = 0;
        for (Document result : results.find()) {
            List<Document> domains = result.getList("domains", Document.class);
            if (domains == null) {
                continue;
            }
            if (domains.stream().anyMatch(PlacementResultStepIdMigration::isPreThresholdFormat)) {
                throw new IllegalStateException("placement_results contains a result saved in the format used "
                        + "before the score threshold (user " + result.get("_id") + "). This release no longer "
                        + "converts it: start a release older than story #79 once to migrate it, then this one.");
            }
            String version = result.getString("questionnaireVersion");
            Map<String, String> steps = stepsByVersion.computeIfAbsent(String.valueOf(version),
                    v -> stepIdsByDomain(versions.definition(version)
                            .orElseGet(() -> questionnaires.defaultQuestionnaire().definition())));
            List<Document> upgraded = withStepIds(domains, steps);
            if (upgraded == null) {
                continue;
            }
            Bson unchanged = Filters.and(Filters.eq("_id", result.get("_id")),
                    Filters.eq("completedAt", result.get("completedAt")));
            if (results.updateOne(unchanged, Updates.set("domains", upgraded)).getModifiedCount() > 0) {
                changed++;
            }
        }
        if (changed > 0) {
            LOG.info("Completed the stepId of {} placement result(s).", changed);
        }
        return changed;
    }

    static Map<String, String> stepIdsByDomain(PlacementDefinition definition) {
        return definition.domains().stream()
                .collect(Collectors.toMap(PlacementDefinition.Domain::id, PlacementDefinition.Domain::stepId));
    }

    /**
     * Copie des thèmes avec leur {@code stepId} complété (documents reçus non modifiés) ; {@code null} si aucun
     * thème n'est à compléter (ou si les thèmes à compléter sont inconnus du questionnaire).
     */
    static List<Document> withStepIds(List<Document> domains, Map<String, String> stepIdsByDomain) {
        List<Document> upgraded = new ArrayList<>(domains.size());
        boolean changed = false;
        for (Document domain : domains) {
            Document d = new Document(domain);
            String stepId = stepIdsByDomain.get(Objects.toString(domain.get("_id"), null));
            if (isBlank(domain.get(STEP_ID)) && stepId != null) {
                d.put(STEP_ID, stepId);
                changed = true;
            }
            upgraded.add(d);
        }
        return changed ? upgraded : null;
    }

    /** Thème enregistré avant le seuil de score (que le modèle Java ne sait pas lire). */
    static boolean isPreThresholdFormat(Document domain) {
        return "PARTIAL".equals(domain.get("mastery"))
                || !(domain.get("scorePercent") instanceof Number)
                || domain.containsKey("selfLevel");
    }

    private static boolean isBlank(Object value) {
        return value == null || value.toString().isBlank();
    }
}
