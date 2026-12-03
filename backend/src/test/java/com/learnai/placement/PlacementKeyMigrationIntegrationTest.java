package com.learnai.placement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.migration.DataMigrationRunner;
import com.learnai.support.Accounts;
import com.learnai.support.InMemoryMongo;
import com.learnai.support.RecordingMailer;
import com.learnai.support.Sessions;
import com.learnai.user.UserRepository;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * Migration 008 : les clés de positionnement de la roadmap par défaut (identifiant de l'apprenant seul, ObjectId
 * quand il est hexadécimal) deviennent {@code userId|ai-engineer}, comme celles des autres roadmaps.
 */
@SpringBootTest
@AutoConfigureMockMvc
class PlacementKeyMigrationIntegrationTest {

    @DynamicPropertySource
    static void mongoProperties(DynamicPropertyRegistry registry) {
        InMemoryMongo.register(registry);
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private RecordingMailer mailer;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository users;

    @Autowired
    private MongoTemplate mongo;

    @Autowired
    private PlacementKeyMigration migration;

    @Autowired
    private LegacyPlacementResultRecovery recovery;

    @Autowired
    private DataMigrationRunner runner;

    @Autowired
    private PlacementKeySweep sweep;

    @Autowired
    private PlacementResultRepository results;

    @Autowired
    private PlacementSkipRepository skips;

    @Autowired
    private PlacementService placementService;

    private String token;
    private String userId;

    @BeforeEach
    void setUp() throws Exception {
        users.deleteAll();
        results.deleteAll();
        skips.deleteAll();
        mailer.clear();
        MvcResult registered = Accounts.register(mvc, mailer, "keys@example.com", "correct-horse-42");
        token = Sessions.token(registered);
        userId = objectMapper.readTree(registered.getResponse().getContentAsString()).path("user").path("id").asText();
    }

    /** Résultat de la roadmap par défaut tel qu'enregistré avant l'uniformisation (_id = ObjectId de l'apprenant). */
    private Document legacyResult(Object id, String completedAt) {
        return new Document("_id", id).append("questionnaireId", "ai-engineer-placement")
                .append("answers", new Document("goal", "llm-apps")).append("goalId", "llm-apps")
                .append("levelId", "PROGRAMMER").append("levelTitle", "Python programmer")
                .append("domains", List.of())
                .append("placementCourses", List.of(new Document("_id", "python-basics").append("title", "Python basics")))
                .append("completedAt", Date.from(Instant.parse(completedAt)));
    }

    private Document raw(String collection, Object id) {
        return mongo.getCollection(collection).find(new Document("_id", id)).first();
    }

    @Test
    void legacyKeysOfTheDefaultRoadmapBecomeUserIdPipeRoadmapId() throws Exception {
        mongo.getCollection("placement_results").insertOne(legacyResult(new ObjectId(userId), "2026-11-30T10:00:00Z"));
        mongo.getCollection("placement_skips").insertOne(new Document("_id", "plain-user")
                .append("skippedAt", Date.from(Instant.parse("2026-11-29T10:00:00Z"))));
        // Clé d'une autre roadmap : déjà au format commun, jamais touchée.
        mongo.getCollection("placement_skips").insertOne(new Document("_id", "plain-user|data")
                .append("skippedAt", Date.from(Instant.parse("2026-11-29T10:00:00Z"))));
        assertThat(migration.legacyKeys()).isEqualTo(2);

        assertThat(migration.migrate()).isEqualTo(2);
        assertThat(migration.migrate()).isZero();
        assertThat(migration.legacyKeys()).isZero();

        assertThat(raw("placement_results", new ObjectId(userId))).isNull();
        Document moved = raw("placement_results", userId + "|ai-engineer");
        assertThat(moved.getString("roadmapId")).isEqualTo("ai-engineer");
        assertThat(moved.getString("levelId")).isEqualTo("PROGRAMMER");
        assertThat(raw("placement_skips", "plain-user")).isNull();
        assertThat(raw("placement_skips", "plain-user|ai-engineer")).isNotNull();
        assertThat(raw("placement_skips", "plain-user|data")).isNotNull();
        assertThat(skips.count()).isEqualTo(2);

        // Lu par l'application sous la nouvelle clé.
        mvc.perform(get("/api/placement").cookie(Sessions.cookie(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.level.id").value("PROGRAMMER"));
        mvc.perform(get("/api/roadmap").cookie(Sessions.cookie(token)))
                .andExpect(jsonPath("$.placement.levelId").value("PROGRAMMER"))
                .andExpect(jsonPath("$.steps[0].courses[0].validatedByPlacement").value(true));
    }

    @Test
    void whenBothKeysExistTheMostRecentDocumentWins() {
        String newKey = PlacementResult.key(userId, null);
        mongo.getCollection("placement_results").insertOne(legacyResult(new ObjectId(userId), "2026-11-30T10:00:00Z")
                .append("levelId", "OLD"));
        mongo.getCollection("placement_results").insertOne(legacyResult(newKey, "2026-12-01T10:00:00Z")
                .append("roadmapId", "ai-engineer").append("levelId", "NEW"));
        String other = "cccccccccccccccccccccccc";
        mongo.getCollection("placement_results").insertOne(legacyResult(other, "2026-12-01T10:00:00Z")
                .append("levelId", "RESTORED-NEWER"));
        mongo.getCollection("placement_results").insertOne(legacyResult(other + "|ai-engineer", "2026-11-01T10:00:00Z")
                .append("roadmapId", "ai-engineer").append("levelId", "OLDER"));

        assertThat(migration.migrate()).isEqualTo(2);

        assertThat(results.count()).isEqualTo(2);
        assertThat(raw("placement_results", newKey).getString("levelId")).isEqualTo("NEW");
        assertThat(raw("placement_results", other + "|ai-engineer").getString("levelId")).isEqualTo("RESTORED-NEWER");
    }

    @Test
    void newDocumentsAreWrittenUnderTheUniformKey() {
        placementService.skip(userId, null);
        placementService.submit(userId, null, PlacementAnswers.answers("llm-apps", 5, 0, 0, 0));
        assertThat(raw("placement_skips", userId + "|ai-engineer")).isNotNull();
        Document stored = raw("placement_results", userId + "|ai-engineer");
        assertThat(stored.getString("roadmapId")).isEqualTo("ai-engineer");
        assertThat(migration.legacyKeys()).isZero();
        assertThat(migration.migrate()).isZero();
    }

    @Test
    void legacyKeysRestoredAfterTheMigrationAreRenamedAtStartup() throws Exception {
        assertThat(runner.applied()).contains(PlacementKeyMigration.ID);
        mongo.getCollection("placement_results").insertOne(legacyResult(new ObjectId(userId), "2026-11-30T10:00:00Z"));

        recovery.run(null);

        assertThat(migration.legacyKeys()).isZero();
        assertThat(recovery.recover()).isZero();
        mvc.perform(get("/api/placement").cookie(Sessions.cookie(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.level.id").value("PROGRAMMER"));
    }

    /**
     * Déploiement progressif : une ancienne instance écrit encore sous l'ancienne clé après la migration ; le
     * balayage périodique le renomme sans attendre un redémarrage.
     */
    @Test
    void legacyKeysWrittenByAnOlderInstanceWhileRunningAreRenamedByThePeriodicSweep() throws Exception {
        assertThat(runner.applied()).contains(PlacementKeyMigration.ID);
        assertThat(migration.hasLegacyKeys()).isFalse();
        assertThat(sweep.sweep()).isZero();

        // Ce qu'écrit une instance d'avant l'uniformisation : _id = ObjectId de l'apprenant, sans roadmapId.
        mongo.getCollection("placement_results").insertOne(legacyResult(new ObjectId(userId), "2026-11-30T10:00:00Z"));
        mongo.getCollection("placement_skips").insertOne(new Document("_id", new ObjectId(userId))
                .append("skippedAt", Date.from(Instant.parse("2026-11-30T09:00:00Z"))));
        assertThat(migration.hasLegacyKeys()).isTrue();

        assertThat(sweep.sweep()).isEqualTo(2);

        assertThat(migration.hasLegacyKeys()).isFalse();
        assertThat(sweep.sweep()).isZero();
        assertThat(raw("placement_skips", userId + "|ai-engineer")).isNotNull();
        mvc.perform(get("/api/placement").cookie(Sessions.cookie(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.level.id").value("PROGRAMMER"));
    }

    @Test
    void theSweepIsScheduled() throws Exception {
        org.springframework.scheduling.annotation.Scheduled scheduled = PlacementKeySweep.class
                .getMethod("sweep").getAnnotation(org.springframework.scheduling.annotation.Scheduled.class);
        assertThat(scheduled.fixedDelayString()).contains("app.placement.key-sweep-interval");
    }
}
