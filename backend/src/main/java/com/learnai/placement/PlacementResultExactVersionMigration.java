package com.learnai.placement;

import com.learnai.migration.DataMigration;
import com.learnai.roadmap.RoadmapService;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.Updates;
import java.util.Optional;
import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;

/**
 * Remplace les versions FIGÉES (story #82, {@link PlacementResultVersionMigration#frozen}) par la version exacte du
 * questionnaire passé (story #88) : l'historique contient désormais le premier questionnaire (story #34), que la
 * migration 003 ne connaissait pas. Un résultat n'est modifié que si sa version enregistrée ne peut PAS l'avoir
 * produit ({@link PlacementResultVersionMigration#matches} : questions répondues, objectif, niveau et titre,
 * thèmes) alors qu'une version connue (historique ou courante) le peut ; les résultats ordinaires (versionnés à
 * l'enregistrement) correspondent toujours à leur version et ne sont pas touchés. Écriture conditionnée par
 * {@code completedAt} et par la version lue. La version figée, plus référencée, est ensuite retirée puis purgée
 * par {@link PlacementQuestionnaireRegistry#purgeUnused()}. Idempotente.
 */
@Component
public class PlacementResultExactVersionMigration implements DataMigration {

    public static final String ID = "009-placement-result-exact-versions";

    private static final Logger LOG = LoggerFactory.getLogger(PlacementResultExactVersionMigration.class);

    private final MongoTemplate mongoTemplate;
    private final PlacementQuestionnaires questionnaires;
    private final PlacementQuestionnaireHistory history;
    private final PlacementQuestionnaireRegistry registry;

    public PlacementResultExactVersionMigration(MongoTemplate mongoTemplate, PlacementQuestionnaires questionnaires,
                                                PlacementQuestionnaireHistory history,
                                                PlacementQuestionnaireRegistry registry) {
        this.mongoTemplate = mongoTemplate;
        this.questionnaires = questionnaires;
        this.history = history;
        this.registry = registry;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public int migrate() {
        MongoCollection<Document> results = mongoTemplate.getCollection(
                mongoTemplate.getCollectionName(PlacementResult.class));
        int changed = 0;
        for (Document result : results.find(Filters.ne(PlacementResultVersionMigration.VERSION, null))) {
            String recorded = result.getString(PlacementResultVersionMigration.VERSION);
            String roadmapId = RoadmapService.roadmapIdOrDefault(result.getString("roadmapId"));
            Optional<PlacementQuestionnaire> current = questionnaires.find(roadmapId);
            if (current.isEmpty()) {
                continue;
            }
            PlacementResultVersionMigration.LegacyResult content = PlacementResultVersionMigration.legacyResult(result);
            boolean explained = registry.definition(recorded)
                    .map(d -> PlacementResultVersionMigration.matches(d, content)).orElse(false);
            if (explained) {
                continue;
            }
            Optional<PlacementResultVersionMigration.Candidate> exact = PlacementResultVersionMigration.choose(
                    PlacementResultVersionMigration.candidates(history, roadmapId, current.get()), content);
            if (exact.isEmpty() || exact.get().version().equals(recorded)) {
                continue;
            }
            registry.register(exact.get().version(), exact.get().definition());
            if (results.updateOne(Filters.and(Filters.eq("_id", result.get("_id")),
                            Filters.eq("completedAt", result.get("completedAt")),
                            Filters.eq(PlacementResultVersionMigration.VERSION, recorded)),
                    Updates.set(PlacementResultVersionMigration.VERSION, exact.get().version()))
                    .getModifiedCount() > 0) {
                changed++;
            }
        }
        if (changed > 0) {
            LOG.info("Replaced the reconstructed questionnaire version of {} placement result(s) by the exact one.",
                    changed);
        }
        return changed;
    }
}
