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
 * Convertit aussi, dans la même écriture, les thèmes au format antérieur au seuil de score (restauration d'une
 * très ancienne sauvegarde) : {@code mastery = PARTIAL} devient {@code NONE} (un thème partiellement connu ne
 * validait pas son module, {@code placementCourses} inchangé), {@code scorePercent} absent est calculé
 * ({@link PlacementRules#scorePercent}) et l'ancien champ {@code selfLevel} est retiré. Si la base contient de tels
 * résultats alors que cette migration est déjà au journal, {@link LegacyPlacementResultRecovery} la rejoue.
 */
@Component
public class PlacementResultStepIdMigration implements DataMigration {

    public static final String ID = "002-placement-result-step-ids";
    static final String STEP_ID = "stepId";
    static final String LEGACY_PARTIAL = "PARTIAL";
    static final String LEGACY_SELF_LEVEL = "selfLevel";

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
            boolean legacy = domains.stream().anyMatch(PlacementResultStepIdMigration::isPreThresholdFormat);
            if (legacy) {
                domains = domains.stream().map(PlacementResultStepIdMigration::upgradePreThreshold).toList();
            }
            String version = result.getString("questionnaireVersion");
            Map<String, String> steps = stepsByVersion.computeIfAbsent(String.valueOf(version),
                    v -> stepIdsByDomain(versions.definition(version)
                            .orElseGet(() -> questionnaires.defaultQuestionnaire().definition())));
            List<Document> upgraded = withStepIds(domains, steps);
            if (upgraded == null) {
                if (!legacy) {
                    continue;
                }
                upgraded = domains;
            }
            Bson unchanged = Filters.and(Filters.eq("_id", result.get("_id")),
                    Filters.eq("completedAt", result.get("completedAt")));
            if (results.updateOne(unchanged, Updates.set("domains", upgraded)).getModifiedCount() > 0) {
                changed++;
            }
        }
        if (changed > 0) {
            LOG.info("Converted or completed the stepId of {} placement result(s).", changed);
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
        return LEGACY_PARTIAL.equals(domain.get("mastery"))
                || !(domain.get("scorePercent") instanceof Number)
                || domain.containsKey(LEGACY_SELF_LEVEL);
    }

    /**
     * Filtre des résultats ayant au moins un thème au format antérieur au seuil (même règle que
     * {@link #isPreThresholdFormat} : PARTIAL, {@code selfLevel} présent, {@code scorePercent} absent ou nul).
     */
    static Bson preThresholdFilter() {
        return Filters.or(Filters.eq("domains.mastery", LEGACY_PARTIAL),
                Filters.exists("domains." + LEGACY_SELF_LEVEL),
                Filters.elemMatch("domains", Filters.eq("scorePercent", null)));
    }

    /** Copie du thème au format courant (le document reçu n'est pas modifié). */
    static Document upgradePreThreshold(Document domain) {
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

    private static boolean isBlank(Object value) {
        return value == null || value.toString().isBlank();
    }
}
