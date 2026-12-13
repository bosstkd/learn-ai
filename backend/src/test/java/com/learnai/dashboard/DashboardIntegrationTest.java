package com.learnai.dashboard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.activity.ActivityKind;
import com.learnai.activity.LearningDay;
import com.learnai.activity.LearningDaysMigration;
import com.learnai.exam.ExamAttempt;
import com.learnai.exam.ExamAttemptRepository;
import com.learnai.progress.CourseProgress;
import com.learnai.progress.CourseProgressRepository;
import com.learnai.roadmap.CourseRepository;
import com.learnai.roadmap.ProgressStatus;
import com.learnai.support.Accounts;
import com.learnai.support.RecordingMailer;
import com.learnai.support.Sessions;
import com.learnai.support.SharedContextIntegrationTest;
import com.learnai.user.UserRepository;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * Story #29 : GET /api/dashboard renvoie exactement ce que contient la base (cours validés, score moyen agrégé,
 * série de jours, flashcards dues) ; les actions d'apprentissage alimentent la série.
 */
class DashboardIntegrationTest extends SharedContextIntegrationTest {

    private static final String ZONE = "Europe/Paris";


    @Autowired
    private MockMvc mvc;

    @Autowired
    private RecordingMailer mailer;

    @Autowired
    private ObjectMapper json;

    @Autowired
    private UserRepository users;

    @Autowired
    private CourseProgressRepository progress;

    @Autowired
    private ExamAttemptRepository attempts;

    @Autowired
    private CourseRepository courses;

    @Autowired
    private LearningDaysMigration migration;

    @Autowired
    private com.learnai.activity.LearningDaysMoreSourcesMigration moreSources;

    @Autowired
    private com.learnai.activity.LearningDaysStartupRepair repair;
    @Autowired
    private com.learnai.activity.StreakSectionCompletionsMigration streakMigration;

    @Autowired
    private MongoTemplate mongo;

    private String userId;
    private String token;

    @BeforeEach
    void setUp() throws Exception {
        users.deleteAll();
        progress.deleteAll();
        attempts.deleteAll();
        mongo.dropCollection(LearningDay.COLLECTION);
        mongo.dropCollection("course_section_reads");
        mongo.dropCollection("flashcard_review_state_backups");
        MvcResult registered = Accounts.register(mvc, mailer, "ada@example.com", "secret123456");
        userId = json.readTree(registered.getResponse().getContentAsString()).at("/user/id").asText();
        token = Sessions.token(registered);
    }

    private JsonNode dashboard() throws Exception {
        String body = mvc.perform(get("/api/dashboard").header("X-Time-Zone", ZONE)
                        .cookie(Sessions.cookie(token)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.readTree(body);
    }

    private static LocalDate today() {
        return LocalDate.now(ZoneId.of(ZONE));
    }

    private void activeOn(LocalDate day) {
        mongo.insert(new LearningDay(LearningDay.key(userId, day.toString()), userId, day.toString(), 1,
                Set.of(ActivityKind.SECTION_COMPLETED), Instant.now(), Instant.now()));
    }

    @Test
    void requiresAuthentication() throws Exception {
        mvc.perform(get("/api/dashboard")).andExpect(status().isUnauthorized());
    }

    @Test
    void aNewLearnerStartsFromZero() throws Exception {
        JsonNode body = dashboard();
        assertThat(body.at("/roadmapId").asText()).isEqualTo("ai-engineer");
        assertThat(body.at("/courses/validatedCourses").asInt()).isZero();
        assertThat(body.at("/courses/totalCourses").asInt()).isEqualTo(courses.findByRoadmapIdOrderByOrderAsc("ai-engineer").size());
        assertThat(body.at("/exams/attempts").asInt()).isZero();
        assertThat(body.at("/exams/averageScorePercent").isNull()).isTrue();
        assertThat(body.at("/streak/current").asInt()).isZero();
        assertThat(body.at("/streak/week").size()).isEqualTo(7);
        assertThat(body.at("/flashcardsDue").asInt()).isZero();
        assertThat(body.at("/timeZone").asText()).isEqualTo(ZONE);
        // story #44 : aucun module validé, action principale = première leçon du parcours
        assertThat(body.at("/modules/validatedModules").asInt()).isZero();
        assertThat(body.at("/modules/totalModules").asInt()).isPositive();
        assertThat(body.at("/modules/percent").asInt()).isZero();
        assertThat(body.at("/primaryAction/kind").asText()).isEqualTo("START_COURSE");
        assertThat(body.at("/primaryAction/courseId").asText()).isEqualTo("python-basics");
        assertThat(body.at("/nextLesson")).isEqualTo(body.at("/primaryAction"));
    }

    @Test
    void theMainActionIsTodaysReviewThenTheLessonInProgress() throws Exception {
        progress.save(new CourseProgress(userId, "python-basics", ProgressStatus.VALIDATED, Instant.now()));
        mvc.perform(put("/api/progress/python-data-structures").cookie(Sessions.cookie(token))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"section\":2}"))
                .andExpect(status().isOk());

        JsonNode body = dashboard();
        // python-basics validé : ses flashcards sont dues => révisions du jour d'abord
        assertThat(body.at("/primaryAction/kind").asText()).isEqualTo("REVIEW_FLASHCARDS");
        assertThat(body.at("/primaryAction/count").asInt()).isEqualTo(body.at("/flashcardsDue").asInt()).isPositive();
        assertThat(body.at("/nextLesson/kind").asText()).isEqualTo("CONTINUE_COURSE");
        assertThat(body.at("/nextLesson/courseId").asText()).isEqualTo("python-data-structures");
        assertThat(body.at("/nextLesson/section").asInt()).isEqualTo(2);

        // modules : même calcul que les statuts d'étape de la roadmap
        JsonNode roadmap = json.readTree(mvc.perform(get("/api/roadmap").cookie(Sessions.cookie(token)))
                .andReturn().getResponse().getContentAsString());
        int total = 0;
        int validated = 0;
        for (JsonNode step : roadmap.at("/steps")) {
            if (step.at("/courses").size() > 0) {
                total++;
                validated += "VALIDATED".equals(step.at("/status").asText()) ? 1 : 0;
            }
        }
        assertThat(body.at("/modules/totalModules").asInt()).isEqualTo(total);
        assertThat(body.at("/modules/validatedModules").asInt()).isEqualTo(validated);
    }

    @Test
    void figuresMatchTheDatabase() throws Exception {
        Instant now = Instant.now();
        progress.save(new CourseProgress(userId, "python-basics", ProgressStatus.VALIDATED, now));
        progress.save(new CourseProgress(userId, "python-data-structures", ProgressStatus.STARTED, now));
        attempts.insert(new ExamAttempt(null, userId, "python-basics", now.minus(Duration.ofDays(2)), 3, 5, 60,
                false, List.of()));
        attempts.insert(new ExamAttempt(null, userId, "python-basics", now.minus(Duration.ofDays(1)), 5, 5, 100,
                true, List.of()));
        attempts.insert(new ExamAttempt(null, userId, "python-data-structures", now, 2, 5, 40, false, List.of()));
        attempts.insert(new ExamAttempt(null, "someone-else", "python-basics", now, 0, 5, 0, false, List.of()));
        LocalDate today = today();
        activeOn(today);
        activeOn(today.minusDays(1));
        activeOn(today.minusDays(2));
        activeOn(today.minusDays(5));
        activeOn(today.minusDays(6));
        activeOn(today.minusDays(7));
        activeOn(today.minusDays(8));

        JsonNode body = dashboard();

        // Valeurs attendues recalculées depuis la base, indépendamment de l'agrégation.
        List<ExamAttempt> mine = attempts.findAll().stream().filter(a -> a.userId().equals(userId)).toList();
        long expectedAverage = Math.round(mine.stream().mapToInt(ExamAttempt::scorePercent).average().orElseThrow());
        assertThat(body.at("/exams/attempts").asInt()).isEqualTo(mine.size()).isEqualTo(3);
        assertThat(body.at("/exams/passedAttempts").asInt()).isEqualTo(1);
        assertThat(body.at("/exams/coursesAttempted").asInt()).isEqualTo(2);
        assertThat(body.at("/exams/averageScorePercent").asLong()).isEqualTo(expectedAverage).isEqualTo(67);
        assertThat(body.at("/exams/averageBestScorePercent").asInt()).isEqualTo(70);

        String roadmap = mvc.perform(get("/api/roadmap").cookie(Sessions.cookie(token)))
                .andReturn().getResponse().getContentAsString();
        JsonNode roadmapProgress = json.readTree(roadmap).at("/progress");
        assertThat(body.at("/courses")).isEqualTo(roadmapProgress);
        assertThat(body.at("/courses/validatedCourses").asInt()).isEqualTo(1);

        assertThat(body.at("/streak/current").asInt()).isEqualTo(3);
        assertThat(body.at("/streak/longest").asInt()).isEqualTo(4);
        assertThat(body.at("/streak/activeToday").asBoolean()).isTrue();
        assertThat(body.at("/streak/totalActiveDays").asInt())
                .isEqualTo((int) mongo.count(new org.springframework.data.mongodb.core.query.Query(), LearningDay.class));
        assertThat(body.at("/streak/lastActiveDay").asText()).isEqualTo(today.toString());
        assertThat(body.at("/streak/week/6/day").asText()).isEqualTo(today.toString());

        // python-basics validé : ses flashcards (jamais révisées) sont toutes dues.
        long cards = mongo.count(org.springframework.data.mongodb.core.query.Query.query(
                org.springframework.data.mongodb.core.query.Criteria.where("courseId").is("python-basics")
                        .and("retiredAt").is(null)), "flashcards");
        assertThat(cards).isPositive();
        assertThat(body.at("/flashcardsDue").asInt()).isLessThanOrEqualTo((int) cards).isPositive();
        assertThat(body.at("/roadmapTitle").asText()).isNotBlank();
    }

    @Test
    void finishingASectionCountsAsTodaysActivity() throws Exception {
        mvc.perform(get("/api/dashboard").header("X-Time-Zone", ZONE).cookie(Sessions.cookie(token)))
                .andExpect(jsonPath("$.streak.activeToday").value(false));
        com.learnai.support.ReadingTime.enough(mongo, userId, "python-basics", 1); // story #161
        mvc.perform(put("/api/progress/python-basics").cookie(Sessions.cookie(token))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"section\":1,\"reachedEnd\":true}"))
                .andExpect(status().isOk());
        com.learnai.support.ReadingTime.enough(mongo, userId, "python-basics", 2); // story #161
        mvc.perform(put("/api/progress/python-basics").cookie(Sessions.cookie(token))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"section\":2,\"reachedEnd\":true}"))
                .andExpect(status().isOk());

        JsonNode body = dashboard();
        assertThat(body.at("/streak/current").asInt()).isEqualTo(1);
        assertThat(body.at("/streak/activeToday").asBoolean()).isTrue();
        LearningDay day = mongo.findById(LearningDay.key(userId, today().toString()), LearningDay.class);
        assertThat(day).isNotNull();
        assertThat(day.events()).isEqualTo(2);
        assertThat(day.kinds()).containsExactly(ActivityKind.SECTION_COMPLETED); // story #156 : fins vues
    }

    /** Story #62 : réafficher une section déjà lue (ou passer son quiz) ne fait pas avancer la série. */
    @Test
    void storySixtyTwoShowingAnAlreadyReadSectionDoesNotCountForTheStreak() throws Exception {
        LocalDate yesterday = today().minusDays(1);
        mongo.insert(new LearningDay(LearningDay.key(userId, yesterday.toString()), userId, yesterday.toString(), 3,
                Set.of(ActivityKind.SECTION_READ, ActivityKind.RECALL_SKIP), Instant.now(), Instant.now()));
        mongo.getCollection("course_section_reads").insertOne(new org.bson.Document("_id", userId + "|python-basics")
                .append("userId", userId).append("courseId", "python-basics")
                .append("readSections", List.of(1)));
        assertThat(dashboard().at("/streak/current").asInt()).isZero();

        mvc.perform(put("/api/progress/python-basics").cookie(Sessions.cookie(token))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"section\":1}"))
                .andExpect(status().isOk());
        JsonNode body = dashboard();
        assertThat(body.at("/streak/current").asInt()).isZero();
        assertThat(body.at("/streak/activeToday").asBoolean()).isFalse();
        assertThat(mongo.findById(LearningDay.key(userId, today().toString()), LearningDay.class).kinds())
                .containsExactly(ActivityKind.SECTION_READ);

        com.learnai.support.ReadingTime.enough(mongo, userId, "python-basics", 2); // story #161
        mvc.perform(put("/api/progress/python-basics").cookie(Sessions.cookie(token))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"section\":2,\"reachedEnd\":true}"))
                .andExpect(status().isOk());
        body = dashboard();
        assertThat(body.at("/streak/current").asInt()).isEqualTo(1);
        assertThat(body.at("/streak/activeToday").asBoolean()).isTrue();
    }

    @Test
    void unknownRoadmapAndInvalidTimeZoneAreRejected() throws Exception {
        mvc.perform(get("/api/dashboard?roadmapId=nope").cookie(Sessions.cookie(token)))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/dashboard").header("X-Time-Zone", "Mars/Olympus").cookie(Sessions.cookie(token)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void theMigrationRebuildsPastLearningDaysFromDatedTraces() throws Exception {
        Instant twoDaysAgo = today().minusDays(2).atTime(12, 0).atZone(ZoneId.of(ZONE)).toInstant();
        Instant yesterday = today().minusDays(1).atTime(12, 0).atZone(ZoneId.of(ZONE)).toInstant();
        dashboard(); // fuseau retenu pour l'apprenant
        attempts.insert(new ExamAttempt(null, userId, "python-basics", twoDaysAgo, 3, 5, 60, false, List.of()));
        attempts.insert(new ExamAttempt(null, userId, "python-basics", yesterday, 5, 5, 100, true, List.of()));
        mongo.getCollection("course_progress").insertOne(new org.bson.Document("userId", userId)
                .append("courseId", "python-basics").append("status", "STARTED")
                .append("lastSectionAt", java.util.Date.from(yesterday)));

        assertThat(migration.migrate()).isGreaterThanOrEqualTo(2);
        assertThat(migration.migrate()).isGreaterThanOrEqualTo(2); // rejouée : même résultat
        LearningDay day = mongo.findById(LearningDay.key(userId, today().minusDays(1).toString()), LearningDay.class);
        assertThat(day.events()).isEqualTo(2);
        assertThat(day.kinds()).containsExactlyInAnyOrder(ActivityKind.EXAM_ATTEMPT, ActivityKind.SECTION_READ);

        JsonNode body = dashboard();
        assertThat(body.at("/streak/current").asInt()).isEqualTo(2);
        assertThat(body.at("/streak/activeToday").asBoolean()).isFalse();
    }

    private static Instant noonDaysAgo(int days) {
        return today().minusDays(days).atTime(12, 0).atZone(ZoneId.of(ZONE)).toInstant();
    }

    /**
     * Story #113 : la migration 013 ajoute les jours que la 012 ignorait (début d'un cours, copies de secours des
     * états de flashcards) et marque les jours reconstitués ; le tableau de bord signale jusqu'à quand.
     */
    @Test
    void theSecondRebuildAddsMoreTracesAndFlagsRebuiltDays() throws Exception {
        dashboard(); // fuseau retenu pour l'apprenant
        mongo.getCollection("course_progress").insertOne(new org.bson.Document("userId", userId)
                .append("courseId", "python-basics").append("status", "VALIDATED")
                .append("updatedAt", java.util.Date.from(noonDaysAgo(5))));
        mongo.getCollection("flashcard_review_state_backups").insertOne(new org.bson.Document("_id", userId + "|c:q1")
                .append("userId", userId).append("cardId", "c:q1")
                .append("lastReviewedAt", java.util.Date.from(noonDaysAgo(4))));
        // Jour reconstitué par la 012 (dernière action AVANT son passage) et jour vécu en direct aujourd'hui.
        Instant before012 = noonDaysAgo(30);
        mongo.insert(new LearningDay(LearningDay.key(userId, today().minusDays(3).toString()), userId,
                today().minusDays(3).toString(), 1, Set.of(ActivityKind.EXAM_ATTEMPT), before012, before012));
        mongo.getCollection("schema_migrations").updateOne(
                new org.bson.Document("_id", LearningDaysMigration.ID),
                new org.bson.Document("$set", new org.bson.Document("appliedAt", java.util.Date.from(noonDaysAgo(2)))),
                new com.mongodb.client.model.UpdateOptions().upsert(true));
        activeOn(today());

        moreSources.migrate();
        moreSources.migrate(); // rejouée : rien de plus
        for (int days : new int[] {5, 4, 3}) {
            LearningDay day = mongo.findById(LearningDay.key(userId, today().minusDays(days).toString()), LearningDay.class);
            assertThat(day).as("day -%d", days).isNotNull();
            assertThat(day.rebuilt()).as("day -%d", days).isTrue();
        }
        assertThat(mongo.findById(LearningDay.key(userId, today().toString()), LearningDay.class).rebuilt()).isNull();

        JsonNode body = dashboard();
        assertThat(body.at("/streak/rebuiltUntil").asText()).isEqualTo(today().minusDays(3).toString());
        assertThat(body.at("/streak/longest").asInt()).isEqualTo(3);
    }

    /**
     * Story #156 : une section n'est TERMINÉE (série) que lorsque sa fin a été vue ; son premier affichage seul ne
     * compte pas, et la fin revue une 2e fois non plus. La date de la première fin est gardée.
     */
    @Test
    void storyOneFiftySixASectionIsFinishedOnlyWhenItsEndWasSeen() throws Exception {
        dashboard(); // fuseau déclaré AVANT toute action (sinon jour UTC != jour de Paris vers minuit)
        mvc.perform(put("/api/progress/python-basics").cookie(Sessions.cookie(token))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"section\":1}"))
                .andExpect(status().isOk());
        assertThat(mongo.findById(LearningDay.key(userId, today().toString()), LearningDay.class).kinds())
                .containsExactly(ActivityKind.SECTION_READ);
        assertThat(dashboard().at("/streak/activeToday").asBoolean()).isFalse();

        com.learnai.support.ReadingTime.enough(mongo, userId, "python-basics", 1); // story #161
        mvc.perform(put("/api/progress/python-basics").cookie(Sessions.cookie(token))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"section\":1,\"scroll\":100,\"reachedEnd\":true}"))
                .andExpect(status().isOk());
        assertThat(dashboard().at("/streak/activeToday").asBoolean()).isTrue();
        com.learnai.support.ReadingTime.enough(mongo, userId, "python-basics", 1); // story #161
        mvc.perform(put("/api/progress/python-basics").cookie(Sessions.cookie(token))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"section\":1,\"reachedEnd\":true}"))
                .andExpect(status().isOk());

        org.bson.Document reading = mongo.getCollection("course_section_reads")
                .find(new org.bson.Document("_id", userId + "|python-basics")).first();
        assertThat(reading.getList("completedSections", Integer.class)).containsExactly(1);
        assertThat(reading.getList("completionDates", java.util.Date.class)).hasSize(1);
        LearningDay day = mongo.findById(LearningDay.key(userId, today().toString()), LearningDay.class);
        assertThat(day.events()).isEqualTo(3);
        assertThat(day.kinds()).containsExactlyInAnyOrder(ActivityKind.SECTION_READ, ActivityKind.SECTION_COMPLETED);
    }

    /**
     * Story #156 : après un incident (jour non écrit), la réparation au démarrage retrouve un jour où l'apprenant n'a
     * fait que TERMINER des sections d'un cours déjà commencé, grâce à leurs dates.
     */
    @Test
    void storyOneFiftySixTheStartupRepairFindsADayOfFinishedSectionsOnly() throws Exception {
        dashboard();
        mongo.getCollection("course_section_reads").insertOne(new org.bson.Document("_id", userId + "|python-basics")
                .append("userId", userId).append("courseId", "python-basics")
                .append("readSections", List.of(1, 2, 3)).append("completedSections", List.of(1, 2, 3))
                .append("updatedAt", java.util.Date.from(noonDaysAgo(10)))
                .append("completionDates", List.of(java.util.Date.from(noonDaysAgo(10)),
                        java.util.Date.from(noonDaysAgo(1)), java.util.Date.from(noonDaysAgo(1).plusSeconds(60)))));
        assertThat(repair.repair()).isGreaterThanOrEqualTo(1);
        LearningDay day = mongo.findById(LearningDay.key(userId, today().minusDays(1).toString()), LearningDay.class);
        assertThat(day.kinds()).containsExactly(ActivityKind.SECTION_COMPLETED);
        assertThat(day.events()).isEqualTo(2);
        assertThat(day.rebuilt()).isTrue();
        assertThat(mongo.findById(LearningDay.key(userId, today().minusDays(10).toString()), LearningDay.class)).isNull();
        assertThat(dashboard().at("/streak/current").asInt()).isEqualTo(1);
    }

    /** Story #113 : au démarrage, une action récente dont le jour n'a pas été écrit est de nouveau comptée. */
    @Test
    void theStartupRepairCountsRecentActionsWhoseDayWasNotWritten() throws Exception {
        dashboard();
        attempts.insert(new ExamAttempt(null, userId, "python-basics", noonDaysAgo(1), 3, 5, 60, false, List.of()));
        attempts.insert(new ExamAttempt(null, userId, "python-basics", noonDaysAgo(10), 3, 5, 60, false, List.of()));
        assertThat(repair.repair()).isGreaterThanOrEqualTo(1);
        LearningDay day = mongo.findById(LearningDay.key(userId, today().minusDays(1).toString()), LearningDay.class);
        assertThat(day.kinds()).containsExactly(ActivityKind.EXAM_ATTEMPT);
        assertThat(day.rebuilt()).isTrue();
        // hors de la période : laissé à la migration
        assertThat(mongo.findById(LearningDay.key(userId, today().minusDays(10).toString()), LearningDay.class)).isNull();
        assertThat(dashboard().at("/streak/current").asInt()).isEqualTo(1);
    }

    /** Story #62 : les jours d'AVANT la règle (section affichée) gardent leur place dans la série. */
    @Test
    void storySixtyTwoTheMigrationKeepsTheStreaksBuiltBeforeTheRule() throws Exception {
        Instant old = noonDaysAgo(2).minus(Duration.ofDays(30)); // avant le passage de la migration au démarrage
        for (int days : new int[] {2, 1}) {
            String day = today().minusDays(days).toString();
            mongo.insert(new LearningDay(LearningDay.key(userId, day), userId, day, 1,
                    Set.of(ActivityKind.SECTION_READ), old, old));
        }
        String recent = today().toString();
        mongo.insert(new LearningDay(LearningDay.key(userId, recent), userId, recent, 1,
                Set.of(ActivityKind.SECTION_READ), Instant.now().plusSeconds(60), Instant.now().plusSeconds(60)));
        assertThat(dashboard().at("/streak/current").asInt()).isZero();

        assertThat(streakMigration.migrate()).isEqualTo(2);
        assertThat(streakMigration.migrate()).isZero(); // rejouée : rien
        JsonNode body = dashboard();
        assertThat(body.at("/streak/current").asInt()).isEqualTo(2); // le jour d'après la règle ne compte pas
        assertThat(body.at("/streak/activeToday").asBoolean()).isFalse();
    }
}
