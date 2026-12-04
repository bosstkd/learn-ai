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

    /**
     * Empreintes SHA-256 des fichiers de questionnaire livrés AVANT le versionnement (contenu exact de
     * {@code placement/ai-engineer.json} aux commits des stories #34 et #52) : l'historique doit les contenir
     * tous, sans modification, pour qu'aucun ancien résultat ne reçoive de version reconstituée (story #88).
     */
    static final java.util.Map<String, String> SHIPPED_BEFORE_VERSIONING = java.util.Map.of(
            "2026-11-29", "9a57a24769a00ae754edc16cf0c1ff8e8d1450612c1e16601095851c0d61f939",
            "2026-11-30", "fd3b5f4eb5335605261b3bee4a467d395f5f4345b86555b2f063da4b1dce4782");

    @Test
    void theHistoryHoldsEveryQuestionnaireServedBeforeVersioning() throws Exception {
        List<PlacementQuestionnaireHistory.Entry> entries = history.of("ai-engineer");
        assertThat(entries).extracting(e -> e.since().toString())
                .containsExactlyElementsOf(new java.util.TreeSet<>(SHIPPED_BEFORE_VERSIONING.keySet()));
        for (var shipped : SHIPPED_BEFORE_VERSIONING.entrySet()) {
            byte[] file = new org.springframework.core.io.ClassPathResource(
                    "placement-history/ai-engineer/" + shipped.getKey() + ".json").getContentAsByteArray();
            assertThat(java.util.HexFormat.of().formatHex(
                    java.security.MessageDigest.getInstance("SHA-256").digest(file)))
                    .as("placement-history/ai-engineer/%s.json must stay the file shipped then", shipped.getKey())
                    .isEqualTo(shipped.getValue());
        }
        PlacementQuestionnaireHistory.Entry first = entries.get(0);
        assertThat(first.definition()).isEqualTo(PlacementFixtures.firstDefinition());
        assertThat(first.definition().domains()).hasSize(3)
                .allSatisfy(d -> assertThat(d.selfAssessment()).isNotNull());
        assertThat(first.definition().questionIds()).contains("programming-self", "math-self", "ml-self")
                .hasSize(13);
        PlacementQuestionnaireHistory.Entry second = entries.get(1);
        assertThat(second.definition()).isEqualTo(PlacementFixtures.historicalDefinition());
        assertThat(second.definition().domains().get(0).knowledge()).hasSize(3);
        assertThat(entries).extracting(PlacementQuestionnaireHistory.Entry::version).doesNotHaveDuplicates()
                .allMatch(v -> v.matches("[0-9a-f]{16}"))
                .doesNotContain(questionnaires.defaultQuestionnaire().version());
    }

    @Test
    void aResultOfTheFirstQuestionnaireGetsItsExactVersionNotAReconstructedOne() {
        PlacementQuestionnaireHistory.Entry first = history.of("ai-engineer").get(0);
        insertLegacy(OLD_USER, first.definition(), "PRACTITIONER", "Machine learning practitioner", "understand",
                "2026-11-29T21:00:00Z");

        assertThat(migration.migrate()).isEqualTo(1);
        assertThat(results.findById(OLD_USER).orElseThrow().questionnaireVersion()).isEqualTo(first.version());
        assertThat(registry.definition(first.version())).contains(first.definition());

        assertThat(keys.migrate()).isEqualTo(1);
        PlacementResponse view = placementService.resultFor(OLD_USER, null);
        assertThat(view.level().title()).isEqualTo("Machine learning practitioner");
        assertThat(view.level().description()).isEqualTo(first.definition().levels().get(3).description());
        assertThat(view.goal().focus()).isEqualTo(first.definition().goalQuestion().options().get(3).focus());
    }

    @Test
    void everyLegacyResultGetsTheVersionItWasTakenWithOrAFrozenOne() {
        PlacementQuestionnaire current = questionnaires.defaultQuestionnaire();
        PlacementQuestionnaireHistory.Entry old = history.of("ai-engineer").get(1);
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
