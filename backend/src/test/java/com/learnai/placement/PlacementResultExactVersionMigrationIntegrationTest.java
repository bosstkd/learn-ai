package com.learnai.placement;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.migration.DataMigrationRunner;
import com.learnai.support.InMemoryMongo;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Migration 009 (story #88) : un résultat auquel la migration 003 avait attribué une version FIGÉE (questionnaire
 * de la story #34 alors absent de l'historique) reçoit la version exacte ; les autres résultats ne bougent pas.
 */
@SpringBootTest
class PlacementResultExactVersionMigrationIntegrationTest {

    private static final String FROZEN_USER = "u-frozen|ai-engineer";
    private static final String ORDINARY_USER = "u-ordinary|ai-engineer";
    private static final String ODD_USER = "u-odd|ai-engineer";

    @DynamicPropertySource
    static void mongoProperties(DynamicPropertyRegistry registry) {
        InMemoryMongo.register(registry);
    }

    @Autowired
    private MongoTemplate mongo;

    @Autowired
    private PlacementResultExactVersionMigration migration;

    @Autowired
    private PlacementQuestionnaireHistory history;

    @Autowired
    private PlacementQuestionnaires questionnaires;

    @Autowired
    private PlacementQuestionnaireRegistry registry;

    @Autowired
    private PlacementResultRepository results;

    @Autowired
    private PlacementService placementService;

    @Autowired
    private ObjectMapper objectMapper;

    @BeforeEach
    void clean() {
        results.deleteAll();
    }

    private Document result(String key, PlacementDefinition passed, String levelId, String levelTitle, String goalId,
                            String version) {
        Document answers = new Document();
        for (String id : passed.questionIds()) {
            answers.append(id, id.equals(passed.goalQuestion().id()) ? goalId : "idk");
        }
        Document domain = new Document("_id", "programming").append("label", "Programming").append("stepId", "python")
                .append("correctAnswers", 0).append("knowledgeQuestions", 3).append("scorePercent", 0)
                .append("mastery", "NONE");
        Document doc = new Document("_id", key).append("questionnaireId", passed.id())
                .append("questionnaireVersion", version).append("answers", answers).append("goalId", goalId)
                .append("levelId", levelId).append("levelTitle", levelTitle).append("domains", List.of(domain))
                .append("placementCourses", List.of()).append("completedAt", Date.from(Instant.parse("2026-11-29T21:00:00Z")))
                .append("roadmapId", "ai-engineer");
        mongo.getCollection("placement_results").insertOne(doc);
        return doc;
    }

    /** Version figée telle que la migration 003 l'attribuait (questionnaire courant + niveau/objectif du résultat). */
    private String frozenVersionFor(Document stored) {
        PlacementDefinition frozen = PlacementResultVersionMigration.frozen(
                questionnaires.defaultQuestionnaire().definition(), PlacementResultVersionMigration.legacyResult(stored));
        String version = PlacementQuestionnaire.versionOf(objectMapper, frozen);
        registry.register(version, frozen);
        return version;
    }

    @Test
    void reconstructedVersionsAreReplacedByTheExactQuestionnaire() {
        PlacementQuestionnaireHistory.Entry first = history.of("ai-engineer").get(0);
        PlacementQuestionnaire current = questionnaires.defaultQuestionnaire();

        Document frozenDoc = result(FROZEN_USER, first.definition(), "PRACTITIONER", "Machine learning practitioner",
                "understand", "pending");
        String frozen = frozenVersionFor(frozenDoc);
        mongo.getCollection("placement_results").updateOne(new Document("_id", FROZEN_USER),
                new Document("$set", new Document("questionnaireVersion", frozen)));
        result(ORDINARY_USER, current.definition(), "BEGINNER", current.definition().levels().get(0).title(),
                current.definition().goalQuestion().options().get(0).id(), current.version());
        Document oddDoc = result(ODD_USER, current.definition(), "GONE", "Stored title", "gone-goal", "pending");
        String oddFrozen = frozenVersionFor(oddDoc);
        mongo.getCollection("placement_results").updateOne(new Document("_id", ODD_USER),
                new Document("$set", new Document("questionnaireVersion", oddFrozen)));

        assertThat(migration.migrate()).isEqualTo(1);

        assertThat(results.findById(FROZEN_USER).orElseThrow().questionnaireVersion()).isEqualTo(first.version());
        assertThat(results.findById(ORDINARY_USER).orElseThrow().questionnaireVersion()).isEqualTo(current.version());
        assertThat(results.findById(ODD_USER).orElseThrow().questionnaireVersion())
                .as("no shipped questionnaire explains it: the reconstructed version stays").isEqualTo(oddFrozen);
        PlacementResponse view = placementService.resultFor("u-frozen", null);
        assertThat(view.level().description()).isEqualTo(first.definition().levels().get(3).description());

        assertThat(migration.migrate()).as("idempotent").isZero();
    }

    @Test
    void theMigrationRunsAfterTheKeyMigration() {
        assertThat(PlacementResultExactVersionMigration.ID).startsWith("009-")
                .isGreaterThan(PlacementKeyMigration.ID);
        assertThat(mongo.getCollection(DataMigrationRunner.COLLECTION)
                .find(new Document("_id", PlacementResultExactVersionMigration.ID)).first()).isNotNull();
    }
}
