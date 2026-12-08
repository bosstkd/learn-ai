package com.learnai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.learnai.auth.RegistrationRateLimitedException;
import com.learnai.auth.RegistrationRateLimiter;
import com.learnai.health.MongoVersionCheck;
import com.learnai.support.Accounts;
import com.learnai.support.RealMongo;
import com.learnai.support.RecordingMailer;
import com.learnai.support.Sessions;
import com.learnai.user.User;
import com.learnai.user.UserRepository;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.junit.jupiter.api.condition.EnabledIf;

/**
 * Dette « base de test simulée » : parcours et comportements propres au serveur vérifiés sur un VRAI
 * MongoDB (Testcontainers, {@code mongo:7} par défaut). Ignoré sans Docker ni serveur externe ;
 * exécuté par la CI GitHub et en local sans Docker par {@code scripts/real-mongo-tests.sh} (mongod 4.4).
 */
@EnabledIf("com.learnai.support.RealMongo#available")
@SpringBootTest
@AutoConfigureMockMvc
class RealMongoIntegrationTest {

    private static final String PASSWORD = "secret123456";

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        RealMongo.register(registry);
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private MongoTemplate mongo;

    @Autowired
    private UserRepository users;

    @Autowired
    private RecordingMailer mailer;

    @Autowired
    private MongoVersionCheck versionCheck;

    @Autowired
    private com.learnai.placement.LegacyPlacementResultRecovery legacyPlacement;

    @Autowired
    private com.learnai.placement.PlacementKeyMigration placementKeys;

    @Autowired
    private com.learnai.exam.ExamStatistics examStatistics;

    @Autowired
    private com.learnai.activity.LearningActivity learningActivity;

    @BeforeEach
    void cleanUp() {
        users.deleteAll();
        mailer.clear();
    }

    private Map<String, Document> indexes(String collection) {
        Map<String, Document> byName = new HashMap<>();
        for (Document index : mongo.getCollection(collection).listIndexes()) {
            byName.put(index.getString("name"), index);
        }
        return byName;
    }

    @Test
    void serverVersionIsTheExpectedOne() {
        assertThat(versionCheck.serverVersion()).isNotBlank();
        String expectedMajor = RealMongo.expectedMajor();
        if (expectedMajor != null) {
            assertThat(versionCheck.serverVersion()).startsWith(expectedMajor + ".");
        }
    }

    @Test
    void uniqueAndTtlIndexesAreCreatedByTheServer() {
        assertThat(indexes("users").get("uk_users_email").getBoolean("unique")).isTrue();
        for (String[] ttl : new String[][] {{"revoked_sessions", "ttl_revoked_sessions"},
                {"login_attempts", "ttl_login_attempts"}, {"registration_attempts", "ttl_registration_attempts"}}) {
            Document index = indexes(ttl[0]).get(ttl[1]);
            assertThat(index).as(ttl[1]).isNotNull();
            assertThat(((Number) index.get("expireAfterSeconds")).longValue()).isZero();
        }
        users.save(new User("dup@example.com", "hash", java.time.Instant.now()));
        assertThatThrownBy(() -> users.save(new User("dup@example.com", "hash", java.time.Instant.now())))
                .isInstanceOf(DuplicateKeyException.class);
    }

    @Test
    void compoundIndexesAreCreatedAndUsedByTheRoadmapQueries() {
        assertThat(indexes("steps").get("ix_steps_roadmap_order").get("key", Document.class).keySet())
                .containsExactly("roadmapId", "order");
        assertThat(indexes("courses").get("ix_courses_roadmap_step_order").get("key", Document.class).keySet())
                .containsExactly("roadmapId", "stepId", "order");
        // Mêmes requêtes que StepRepository/CourseRepository.findByRoadmapIdOrderByOrderAsc.
        Document steps = mongo.getCollection("steps").find(new Document("roadmapId", "ai-engineer"))
                .sort(new Document("order", 1)).explain();
        Document courses = mongo.getCollection("courses").find(new Document("roadmapId", "ai-engineer"))
                .sort(new Document("order", 1)).explain();
        assertThat(steps.toJson()).contains("IXSCAN").contains("ix_steps_roadmap_order");
        assertThat(courses.toJson()).contains("IXSCAN").contains("ix_courses_roadmap_step_order");
    }

    @Test
    void fullSessionLifecycleWorksOnARealServer() throws Exception {
        String token = Sessions.token(Accounts.register(mvc, mailer, "ada@example.com", PASSWORD));

        mvc.perform(get("/api/roadmap").cookie(Sessions.cookie(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("ai-engineer"));
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"ada@example.com\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isCreated()); // email existant : même réponse (pas d'énumération)

        mvc.perform(post("/api/auth/logout").cookie(Sessions.cookie(token))).andExpect(status().isNoContent());
        mvc.perform(get("/api/roadmap").cookie(Sessions.cookie(token))).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/health")).andExpect(status().isOk());
    }

    @Test
    void registrationLimiterIsAtomicUnderConcurrency() throws Exception {
        RegistrationRateLimiter limiter = new RegistrationRateLimiter(mongo, Clock.systemUTC(), 10, Duration.ofHours(1));
        String client = "198.51.100." + System.nanoTime() % 200;
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Callable<Boolean>> calls = new ArrayList<>();
            for (int i = 0; i < 25; i++) {
                calls.add(() -> {
                    try {
                        limiter.acquire(client);
                        return true;
                    } catch (RegistrationRateLimitedException e) {
                        return false;
                    }
                });
            }
            int accepted = 0;
            for (Future<Boolean> result : pool.invokeAll(calls)) {
                accepted += result.get() ? 1 : 0;
            }
            assertThat(accepted).isEqualTo(10);
        } finally {
            pool.shutdownNow();
        }
    }

    /** Filtre des résultats au format antérieur au seuil ($elemMatch sur null = champ absent) sur le vrai serveur. */
    @Test
    void preThresholdPlacementResultsAreFoundByTheRecoveryQuery() {
        var results = mongo.getCollection("placement_results");
        results.deleteMany(new org.bson.Document());
        try {
            org.bson.Document current = new org.bson.Document("_id", "math").append("scorePercent", 66)
                    .append("mastery", "NONE");
            results.insertOne(new org.bson.Document("_id", "current").append("domains", java.util.List.of(current)));
            org.assertj.core.api.Assertions.assertThat(legacyPlacement.legacyResults()).isZero();
            results.insertOne(new org.bson.Document("_id", "no-score").append("domains", java.util.List.of(current,
                    new org.bson.Document("_id", "ml").append("mastery", "NONE"))));
            results.insertOne(new org.bson.Document("_id", "partial").append("domains", java.util.List.of(
                    new org.bson.Document("_id", "ml").append("mastery", "PARTIAL").append("scorePercent", 33))));
            results.insertOne(new org.bson.Document("_id", "self-level").append("domains", java.util.List.of(
                    new org.bson.Document(current).append("selfLevel", 2))));
            org.assertj.core.api.Assertions.assertThat(legacyPlacement.legacyResults()).isEqualTo(3);
        } finally {
            results.deleteMany(new org.bson.Document());
        }
    }

    /** Story #91 : la réparation de l'ancien format de progression (story #96) lit des index épars, jamais la collection. */
    @Test
    void theLegacyProgressGuardUsesItsSparseIndexes() {
        new com.learnai.progress.LegacyProgressFormatRepair(mongo, java.time.Clock.systemUTC()).repair();
        Map<String, Document> progressIndexes = indexes("course_progress");
        org.assertj.core.api.Assertions.assertThat(progressIndexes.get(
                com.learnai.progress.LegacyProgressFormatRepair.SOURCE_INDEX).getBoolean("sparse")).isTrue();
        org.assertj.core.api.Assertions.assertThat(progressIndexes.get(
                com.learnai.progress.LegacyProgressFormatRepair.STATUS_BEFORE_PLACEMENT_INDEX).getBoolean("sparse"))
                .isTrue();
        var progress = mongo.getCollection("course_progress");
        progress.insertOne(new Document("userId", "guard-explain").append("courseId", "c").append("status", "STARTED"));
        try {
            List<String> expected = List.of(com.learnai.progress.LegacyProgressFormatRepair.SOURCE_INDEX,
                    com.learnai.progress.LegacyProgressFormatRepair.STATUS_BEFORE_PLACEMENT_INDEX);
            List<org.bson.conversions.Bson> filters = com.learnai.progress.LegacyProgressFormatRepair.legacyFilters();
            for (int i = 0; i < filters.size(); i++) {
                Document plan = progress.find(filters.get(i)).limit(1).explain();
                org.assertj.core.api.Assertions.assertThat(plan.toJson()).contains("IXSCAN")
                        .contains(expected.get(i)).doesNotContain("COLLSCAN");
            }
        } finally {
            progress.deleteMany(new Document("userId", "guard-explain"));
        }
    }

    /** Filtre des anciennes clés de positionnement ($not + $regex, ObjectId compris) sur le vrai serveur. */
    @Test
    void legacyPlacementKeysAreFoundAndRenamedOnARealServer() {
        var results = mongo.getCollection("placement_results");
        var skips = mongo.getCollection("placement_skips");
        results.deleteMany(new org.bson.Document());
        skips.deleteMany(new org.bson.Document());
        try {
            org.bson.types.ObjectId user = new org.bson.types.ObjectId();
            results.insertOne(new org.bson.Document("_id", user).append("completedAt", new java.util.Date()));
            results.insertOne(new org.bson.Document("_id", "u2|data").append("completedAt", new java.util.Date()));
            skips.insertOne(new org.bson.Document("_id", "u3").append("skippedAt", new java.util.Date()));
            org.assertj.core.api.Assertions.assertThat(placementKeys.legacyKeys()).isEqualTo(2);
            org.assertj.core.api.Assertions.assertThat(placementKeys.migrate()).isEqualTo(2);
            org.assertj.core.api.Assertions.assertThat(placementKeys.legacyKeys()).isZero();
            org.assertj.core.api.Assertions.assertThat(results.find(new org.bson.Document("_id",
                    user.toHexString() + "|ai-engineer")).first()).isNotNull();
            org.assertj.core.api.Assertions.assertThat(skips.find(new org.bson.Document("_id", "u3|ai-engineer"))
                    .first()).isNotNull();
        } finally {
            results.deleteMany(new org.bson.Document());
            skips.deleteMany(new org.bson.Document());
        }
    }

    /** Story #29 : l'agrégation du tableau de bord ($group, $cond) et le journal des jours sur un vrai serveur. */
    @Test
    void dashboardAggregationAndLearningDaysWorkOnARealServer() {
        String user = "dashboard-real-" + System.nanoTime();
        java.time.Instant now = java.time.Instant.now();
        mongo.insert(new com.learnai.exam.ExamAttempt(null, user, "python-basics", now, 3, 5, 60, false,
                java.util.List.of()));
        mongo.insert(new com.learnai.exam.ExamAttempt(null, user, "python-basics", now, 5, 5, 100, true,
                java.util.List.of()));
        mongo.insert(new com.learnai.exam.ExamAttempt(null, user, "math-linear-algebra", now, 2, 5, 40, false,
                java.util.List.of()));
        com.learnai.exam.ExamStatistics.Summary summary = examStatistics.summary(user,
                java.util.List.of("python-basics", "math-linear-algebra"));
        assertThat(summary).isEqualTo(new com.learnai.exam.ExamStatistics.Summary(3, 1, 2, 67, 70));

        learningActivity.record(user, com.learnai.activity.ActivityKind.SECTION_READ, java.time.ZoneOffset.UTC);
        learningActivity.record(user, com.learnai.activity.ActivityKind.EXAM_ATTEMPT, java.time.ZoneOffset.UTC);
        assertThat(learningActivity.activeDays(user))
                .containsExactly(java.time.LocalDate.ofInstant(java.time.Instant.now(), java.time.ZoneOffset.UTC));
        Document day = mongo.getCollection(com.learnai.activity.LearningDay.COLLECTION)
                .find(new Document("userId", user)).first();
        assertThat(day.getInteger("events")).isEqualTo(2);
        assertThat(day.getList("kinds", String.class)).containsExactly("SECTION_READ", "EXAM_ATTEMPT");
    }
}
