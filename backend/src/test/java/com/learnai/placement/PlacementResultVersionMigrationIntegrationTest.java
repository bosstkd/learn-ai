package com.learnai.placement;

import static org.assertj.core.api.Assertions.assertThat;

import com.learnai.migration.DataMigrationRunner;
import com.learnai.support.InMemoryMongo;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Date;
import java.util.List;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Migration 003 : les résultats enregistrés avant le versionnement reçoivent la version du questionnaire
 * qu'ils ont passé (historique ou courant), sinon une version figée ; leur affichage passe ensuite par cette
 * version comme tout résultat.
 */
@SpringBootTest
class PlacementResultVersionMigrationIntegrationTest {

    private static final String OLD_USER = "aaaaaaaaaaaaaaaaaaaaaaaa";
    private static final String RECENT_USER = "bbbbbbbbbbbbbbbbbbbbbbbb";
    private static final String ODD_USER = "cccccccccccccccccccccccc";

    @DynamicPropertySource
    static void mongoProperties(DynamicPropertyRegistry registry) {
        InMemoryMongo.register(registry);
    }

    @Autowired
    private MongoTemplate mongo;

    @Autowired
    private PlacementResultVersionMigration migration;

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
    private PlacementKeyMigration keys;

    @BeforeEach
    void clean() {
        results.deleteAll();
    }

    /** Ancien résultat tel qu'enregistré avant la story #74 (pas de questionnaireVersion ; _id = ObjectId de l'apprenant). */
    private void insertLegacy(String user, PlacementDefinition passed, String levelId, String levelTitle, String goalId,
                              String completedAt) {
        Document answers = new Document();
        for (String id : passed.questionIds()) {
            answers.append(id, id.equals(passed.goalQuestion().id()) ? goalId : "idk");
        }
        Document domain = new Document("_id", "programming").append("label", "Programming").append("stepId", "python")
                .append("correctAnswers", 0).append("knowledgeQuestions", 3).append("scorePercent", 0).append("mastery", "NONE");
        mongo.getCollection("placement_results").insertOne(new Document("_id", new ObjectId(user))
                .append("questionnaireId", passed.id()).append("answers", answers).append("goalId", goalId)
                .append("levelId", levelId).append("levelTitle", levelTitle).append("domains", List.of(domain))
                .append("placementCourses", List.of()).append("completedAt", Date.from(Instant.parse(completedAt))));
    }

    @Test
    void theHistoryHoldsTheQuestionnaireInServiceBeforeVersioning() {
        List<PlacementQuestionnaireHistory.Entry> entries = history.of("ai-engineer");
        assertThat(entries).hasSize(1);
        PlacementQuestionnaireHistory.Entry entry = entries.get(0);
        assertThat(entry.since()).isEqualTo(LocalDate.parse("2026-11-30"));
        assertThat(entry.definition()).isEqualTo(PlacementFixtures.historicalDefinition());
        assertThat(entry.version()).matches("[0-9a-f]{16}")
                .isNotEqualTo(questionnaires.defaultQuestionnaire().version());
        assertThat(entry.definition().domains().get(0).knowledge()).hasSize(3);
    }

    @Test
    void everyLegacyResultGetsTheVersionItWasTakenWithOrAFrozenOne() {
        PlacementQuestionnaire current = questionnaires.defaultQuestionnaire();
        PlacementQuestionnaireHistory.Entry old = history.of("ai-engineer").get(0);
        insertLegacy(OLD_USER, old.definition(), "PROGRAMMER", "Python programmer", "ml-engineer", "2026-12-01T10:00:00Z");
        insertLegacy(RECENT_USER, current.definition(), "BEGINNER", "Beginner", "llm-apps", "2026-12-02T10:00:00Z");
        insertLegacy(ODD_USER, current.definition(), "GONE", "Stored title", "gone-goal", "2026-12-02T10:00:00Z");

        assertThat(migration.migrate()).isEqualTo(3);

        assertThat(results.findById(OLD_USER).orElseThrow().questionnaireVersion()).isEqualTo(old.version());
        assertThat(registry.definition(old.version())).contains(old.definition());
        assertThat(results.findById(RECENT_USER).orElseThrow().questionnaireVersion()).isEqualTo(current.version());
        String frozen = results.findById(ODD_USER).orElseThrow().questionnaireVersion();
        assertThat(frozen).matches("[0-9a-f]{16}").isNotIn(old.version(), current.version());
        assertThat(registry.definition(frozen)).isPresent();

        // Affichage résolu par la version, plus par un repli sur les valeurs brutes (après l'uniformisation des
        // clés, migration 008).
        assertThat(keys.migrate()).isEqualTo(3);
        PlacementResponse oldView = placementService.resultFor(OLD_USER, null);
        assertThat(oldView.level().title()).isEqualTo("Python programmer");
        assertThat(oldView.level().description()).isNotBlank();
        assertThat(oldView.goal().label()).isEqualTo("Become a machine learning engineer");
        PlacementResponse oddView = placementService.resultFor(ODD_USER, null);
        assertThat(oddView.level().title()).isEqualTo("Stored title");
        assertThat(oddView.goal().label()).isEqualTo("gone-goal");

        // Idempotente : plus rien à versionner.
        assertThat(migration.migrate()).isZero();
    }

    @Test
    void aVersionedOrReplacedResultIsNotTouched() {
        PlacementQuestionnaire current = questionnaires.defaultQuestionnaire();
        insertLegacy(OLD_USER, current.definition(), "BEGINNER", "Beginner", "llm-apps", "2026-12-02T10:00:00Z");
        mongo.getCollection("placement_results").updateOne(new Document("_id", new ObjectId(OLD_USER)),
                new Document("$set", new Document("questionnaireVersion", "0123456789abcdef")));
        assertThat(migration.migrate()).isZero();
        assertThat(results.findById(OLD_USER).orElseThrow().questionnaireVersion()).isEqualTo("0123456789abcdef");
    }

    @Test
    void theMigrationIsRegisteredAfterTheStepIdOne() {
        assertThat(PlacementResultVersionMigration.ID).startsWith("003-")
                .isGreaterThan(PlacementResultStepIdMigration.ID);
        assertThat(mongo.getCollection(DataMigrationRunner.COLLECTION)
                .find(new Document("_id", PlacementResultVersionMigration.ID)).first()).isNotNull();
    }
}
