package com.learnai.placement;

import com.learnai.support.Accounts;
import com.learnai.support.RecordingMailer;
import static com.learnai.placement.PlacementAnswers.answers;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.lessThan;
import static org.hamcrest.Matchers.lessThanOrEqualTo;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.auth.RegisterRequest;
import com.learnai.progress.CourseProgress;
import com.learnai.progress.CourseProgressRepository;
import com.learnai.progress.LegacyProgressFormatRepair;
import com.learnai.progress.ProgressService;
import com.learnai.roadmap.ProgressStatus;
import com.learnai.support.InMemoryMongo;
import com.learnai.support.Sessions;
import com.learnai.user.UserRepository;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest
@AutoConfigureMockMvc
class PlacementIntegrationTest {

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
    private UserRepository userRepository;

    @Autowired
    private CourseProgressRepository progressRepository;

    @Autowired
    private PlacementResultRepository resultRepository;

    @Autowired
    private PlacementSkipRepository skipRepository;

    @Autowired
    private MongoTemplate mongoTemplate;

    @Autowired
    private ProgressService progressService;

    @Autowired
    private LegacyProgressFormatRepair legacyRepair;

    @Autowired
    private PlacementResultStepIdMigration stepIds;

    @Autowired
    private LegacyPlacementResultRecovery recovery;

    @Autowired
    private PlacementKeyMigration keys;

    private String userId;
    private String token;

    @BeforeEach
    void setUp() throws Exception {
        userRepository.deleteAll();
        progressRepository.deleteAll();
        resultRepository.deleteAll();
        skipRepository.deleteAll();
        MvcResult registered = Accounts.register(mvc, mailer, "ada@example.com", "secret123456");
        String body = registered.getResponse().getContentAsString();
        JsonNode json = objectMapper.readTree(body);
        userId = json.at("/user/id").asText();
        token = Sessions.token(registered);
    }

    private ResultActions submit(Map<String, String> answers) throws Exception {
        return mvc.perform(post("/api/placement").cookie(Sessions.cookie(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("answers", answers))));
    }

    private ResultActions authGet(String path) throws Exception {
        return mvc.perform(get(path).cookie(Sessions.cookie(token)));
    }

    private Map<String, CourseProgress> progressByCourse() {
        return progressRepository.findByUserId(userId).stream()
                .collect(Collectors.toMap(CourseProgress::getCourseId, c -> c));
    }

    @Test
    void endpointsRequireAuthentication() throws Exception {
        mvc.perform(get("/api/placement/questionnaire")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/placement")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/placement").contentType(MediaType.APPLICATION_JSON).content("{\"answers\":{}}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/placement/skip")).andExpect(status().isUnauthorized());
    }

    @Test
    void questionnaireLists10To21QuestionsWithoutTheAnswers() throws Exception {
        authGet("/api/placement/questionnaire")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalQuestions").value(allOf(greaterThanOrEqualTo(10), lessThanOrEqualTo(21))))
                .andExpect(jsonPath("$.estimatedMinutes").value(lessThan(10)))
                .andExpect(jsonPath("$.masteryThresholdPercent").value(80))
                .andExpect(jsonPath("$.questions", hasSize(21)))
                .andExpect(jsonPath("$.questions[0].kind").value("GOAL"))
                .andExpect(jsonPath("$.questions[1].kind").value("KNOWLEDGE"))
                .andExpect(jsonPath("$.questions[*].domain").value(hasItem("programming")))
                .andExpect(jsonPath("$.questions[*].domain").value(hasItem("math")))
                .andExpect(jsonPath("$.questions[*].domain").value(hasItem("ml")))
                .andExpect(jsonPath("$.questions[*].domain").value(hasItem("dl")))
                .andExpect(content().string(not(org.hamcrest.Matchers.containsString("correct"))));
    }

    @Test
    void skippingTheQuestionnaireStartsAtTheFirstModule() throws Exception {
        authGet("/api/placement")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("No placement result yet."));
        authGet("/api/roadmap")
                .andExpect(jsonPath("$.placement").doesNotExist())
                .andExpect(jsonPath("$.steps[0].status").value("AVAILABLE"))
                .andExpect(jsonPath("$.steps[1].status").value("LOCKED"))
                .andExpect(jsonPath("$.progress.validatedCourses").value(0));
        authGet("/api/courses/python-basics").andExpect(status().isOk());
    }

    @Test
    void skippingIsStoredOnTheServerSoTheRoadmapNoLongerInvites() throws Exception {
        authGet("/api/roadmap").andExpect(jsonPath("$.placementSkippedAt").doesNotExist());

        mvc.perform(post("/api/placement/skip").cookie(Sessions.cookie(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.skippedAt").isNotEmpty());
        // Idempotent : ignorer de nouveau ne crée pas de second document.
        mvc.perform(post("/api/placement/skip").cookie(Sessions.cookie(token))).andExpect(status().isOk());
        assertThat(skipRepository.count()).isEqualTo(1);
        assertThat(skipRepository.findById(PlacementResult.key(userId, "ai-engineer"))).isPresent();

        // Rien n'est validé ni enregistré comme résultat : on commence au premier module.
        authGet("/api/roadmap")
                .andExpect(jsonPath("$.placementSkippedAt").isNotEmpty())
                .andExpect(jsonPath("$.placement").doesNotExist())
                .andExpect(jsonPath("$.steps[0].status").value("AVAILABLE"))
                .andExpect(jsonPath("$.progress.validatedCourses").value(0));
        authGet("/api/placement").andExpect(status().isNotFound());
        assertThat(progressRepository.findByUserId(userId)).isEmpty();

        // Le questionnaire reste disponible ensuite (profil) : son résultat s'affiche.
        submit(answers("llm-apps", 5, 0, 0, 0)).andExpect(status().isOk());
        authGet("/api/roadmap").andExpect(jsonPath("$.placement.levelId").value("PROGRAMMER"));
    }

    @Test
    void skippingIsRecordedPerLearner() throws Exception {
        mvc.perform(post("/api/placement/skip").cookie(Sessions.cookie(token))).andExpect(status().isOk());
        MvcResult other = Accounts.register(mvc, mailer, "grace@example.com", "secret123456");
        mvc.perform(get("/api/roadmap").cookie(Sessions.cookie(Sessions.token(other))))
                .andExpect(jsonPath("$.placementSkippedAt").doesNotExist());
    }

    @Test
    void assignsAStartingLevelAndValidatesMasteredCoursesByPlacement() throws Exception {
        // Programmation 4/5 = 80 % (une erreur tolérée), maths 3/5 = 60 % (sous le seuil de 80 %).
        submit(answers("llm-apps", 4, 3, 0, 0))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.level.id").value("PROGRAMMER"))
                .andExpect(jsonPath("$.level.title").value("Python programmer"))
                .andExpect(jsonPath("$.level.description").isNotEmpty())
                .andExpect(jsonPath("$.goal.id").value("llm-apps"))
                .andExpect(jsonPath("$.goal.focus").isNotEmpty())
                .andExpect(jsonPath("$.domains[*].mastery").value(contains("MASTERED", "NONE", "NONE", "NONE")))
                .andExpect(jsonPath("$.domains[*].scorePercent").value(contains(80, 60, 0, 0)))
                .andExpect(jsonPath("$.masteryThresholdPercent").value(80))
                .andExpect(jsonPath("$.domains[1].correctAnswers").value(3))
                .andExpect(jsonPath("$.domains[1].knowledgeQuestions").value(5))
                .andExpect(jsonPath("$.placementValidatedCourses[*].id").value(contains(
                        "python-basics", "python-data-structures", "python-oop-and-modules", "python-numpy-pandas")))
                .andExpect(jsonPath("$.placementValidatedCourses[0].title").value("Python Basics"))
                .andExpect(jsonPath("$.startingPoint.stepId").value("mathematics"))
                .andExpect(jsonPath("$.startingPoint.courseId").value("math-linear-algebra"))
                .andExpect(jsonPath("$.completedAt").isNotEmpty());

        authGet("/api/roadmap")
                .andExpect(jsonPath("$.placement.levelId").value("PROGRAMMER"))
                .andExpect(jsonPath("$.placement.levelTitle").value("Python programmer"))
                .andExpect(jsonPath("$.steps[0].status").value("VALIDATED"))
                .andExpect(jsonPath("$.steps[0].courses[*].validatedByPlacement").value(everyItem(org.hamcrest.Matchers.is(true))))
                .andExpect(jsonPath("$.steps[1].status").value("AVAILABLE"))
                .andExpect(jsonPath("$.steps[1].courses[0].validatedByPlacement").value(false))
                .andExpect(jsonPath("$.progress.validatedCourses").value(4));

        // Les cours validés par positionnement restent accessibles.
        authGet("/api/courses/python-basics").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("VALIDATED"));
        authGet("/api/placement").andExpect(status().isOk()).andExpect(jsonPath("$.level.id").value("PROGRAMMER"));
    }

    @Test
    void masteringEveryThemeValidatesTheFourModulesAndStartsWithLlms() throws Exception {
        submit(answers("llm-apps", 5, 5, 5, 5))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.level.id").value("DEEP_LEARNER"))
                .andExpect(jsonPath("$.placementValidatedCourses", hasSize(16)))
                .andExpect(jsonPath("$.startingPoint.stepId").value("llm"));
        authGet("/api/roadmap")
                .andExpect(jsonPath("$.steps[3].id").value("deep-learning"))
                .andExpect(jsonPath("$.steps[3].status").value("VALIDATED"))
                .andExpect(jsonPath("$.steps[4].status").value("AVAILABLE"))
                .andExpect(jsonPath("$.steps[5].status").value("AVAILABLE"));
    }

    private Document legacyResult(Document... domains) {
        return new Document("_id", new org.bson.types.ObjectId(userId))
                .append("questionnaireId", "ai-engineer-placement").append("goalId", "llm-apps")
                .append("levelId", "BEGINNER").append("levelTitle", "Beginner")
                .append("domains", List.of(domains))
                .append("placementCourses", List.of(new Document("_id", "python-basics").append("title", "Python basics")))
                .append("completedAt", new java.util.Date());
    }

    @Test
    void theStepIdOfAnOldResultIsCompletedByTheMigrationThenReadable() throws Exception {
        Document withoutStep = new Document("_id", "math").append("label", "Mathematics")
                .append("correctAnswers", 2).append("knowledgeQuestions", 3).append("scorePercent", 66)
                .append("mastery", "NONE");
        Document withStep = new Document("_id", "programming").append("label", "Programming")
                .append("stepId", "python").append("correctAnswers", 3).append("knowledgeQuestions", 3)
                .append("scorePercent", 100).append("mastery", "MASTERED");
        Document unknown = new Document("_id", "retired-domain").append("label", "Retired")
                .append("correctAnswers", 0).append("knowledgeQuestions", 3).append("scorePercent", 0)
                .append("mastery", "NONE");
        Document legacy = legacyResult(withStep, withoutStep, unknown);
        mongoTemplate.getCollection("placement_results").insertOne(legacy);

        assertThat(stepIds.migrate()).isEqualTo(1);
        assertThat(stepIds.migrate()).isZero();
        assertThat(keys.migrate()).isEqualTo(1); // ancienne clé (ObjectId de l'apprenant) uniformisée

        Document stored = mongoTemplate.getCollection("placement_results").find().first();
        List<Document> domains = stored.getList("domains", Document.class);
        assertThat(domains).extracting(d -> d.get("stepId")).containsExactly("python", "mathematics", null);
        assertThat(domains).extracting(d -> d.get("scorePercent")).containsExactly(100, 66, 0);
        assertThat(stored.get("placementCourses")).isEqualTo(legacy.get("placementCourses"));
        authGet("/api/placement")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.domains[1].id").value("math"))
                .andExpect(jsonPath("$.domains[1].stepId").value("mathematics"))
                .andExpect(jsonPath("$.domains[0].stepId").value("python"));
        authGet("/api/roadmap")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.steps[0].courses[0].validatedByPlacement").value(true));
    }

    private static Document preThresholdMath() {
        return new Document("_id", "math").append("label", "Mathematics").append("selfLevel", 2)
                .append("correctAnswers", 2).append("knowledgeQuestions", 3).append("mastery", "PARTIAL");
    }

    private static Document preThresholdProgramming() {
        return new Document("_id", "programming").append("label", "Programming").append("stepId", "python")
                .append("correctAnswers", 3).append("knowledgeQuestions", 3).append("mastery", "MASTERED");
    }

    /** Dette « Anciens résultats au format d'avant le seuil » : convertis sans version antérieure de l'application. */
    @Test
    void aResultInThePreThresholdFormatIsConvertedByTheMigrationThenReadable() throws Exception {
        mongoTemplate.getCollection("placement_results")
                .insertOne(legacyResult(preThresholdProgramming(), preThresholdMath()));

        assertThat(stepIds.migrate()).isEqualTo(1);
        assertThat(stepIds.migrate()).isZero();
        assertThat(keys.migrate()).isEqualTo(1); // ancienne clé (ObjectId de l'apprenant) uniformisée

        Document stored = mongoTemplate.getCollection("placement_results").find().first();
        List<Document> domains = stored.getList("domains", Document.class);
        assertThat(domains).extracting(d -> d.get("mastery")).containsExactly("MASTERED", "NONE");
        assertThat(domains).extracting(d -> d.get("scorePercent")).containsExactly(100, 66);
        assertThat(domains).extracting(d -> d.get("stepId")).containsExactly("python", "mathematics");
        assertThat(domains).noneMatch(d -> d.containsKey("selfLevel"));
        assertThat(recovery.legacyResults()).isZero();
        authGet("/api/placement")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.domains[1].id").value("math"))
                .andExpect(jsonPath("$.domains[1].scorePercent").value(66));
    }

    /**
     * Ancienne sauvegarde restaurée alors que les migrations sont déjà au journal : le démarrage rejoue les
     * migrations du positionnement (conversion, version, tolérance d'une erreur => 2/3 maîtrisé).
     */
    @Test
    void aPreThresholdResultRestoredAfterTheMigrationsIsRecoveredAtStartup() throws Exception {
        mongoTemplate.getCollection("placement_results")
                .insertOne(legacyResult(preThresholdProgramming(), preThresholdMath()));
        assertThat(recovery.legacyResults()).isEqualTo(1);

        recovery.run(null);

        assertThat(recovery.legacyResults()).isZero();
        Document stored = mongoTemplate.getCollection("placement_results").find().first();
        assertThat(stored.getString("questionnaireVersion")).isNotBlank();
        List<Document> domains = stored.getList("domains", Document.class);
        assertThat(domains).extracting(d -> d.get("mastery")).containsExactly("MASTERED", "MASTERED");
        assertThat(domains).extracting(d -> d.get("scorePercent")).containsExactly(100, 66);
        authGet("/api/placement")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.domains[1].mastery").value("MASTERED"));
        assertThat(recovery.recover()).isZero();
    }

    @Test
    void currentResultsAreNotSeenAsPreThreshold() throws Exception {
        submit(answers("llm-apps", 3, 2, 0, 0)).andExpect(status().isOk());
        assertThat(recovery.legacyResults()).isZero();
    }

    @Test
    void migrationLeavesCurrentResultsUntouched() throws Exception {
        submit(answers("llm-apps", 3, 2, 0, 0)).andExpect(status().isOk());
        Document before = mongoTemplate.getCollection("placement_results").find().first();
        assertThat(stepIds.migrate()).isZero();
        assertThat(mongoTemplate.getCollection("placement_results").find().first()).isEqualTo(before);
    }

    @Test
    void retakingReplacesPreviousPlacementButKeepsExamProgress() throws Exception {
        // Validé par examen avant le positionnement / commencé avant le positionnement.
        progressRepository.save(new CourseProgress(userId, "python-basics", ProgressStatus.VALIDATED, Instant.now()));
        progressRepository.save(new CourseProgress(userId, "python-oop-and-modules", ProgressStatus.STARTED, Instant.now()));

        submit(answers("ml-engineer", 5, 5, 0, 0))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.level.id").value("QUANTITATIVE"))
                .andExpect(jsonPath("$.placementValidatedCourses[*].id").value(not(hasItem("python-basics"))))
                .andExpect(jsonPath("$.startingPoint.courseId").value("ml-fundamentals"));
        // Le positionnement n'écrit rien dans course_progress : la progression d'apprentissage est intacte.
        Map<String, CourseProgress> after = progressByCourse();
        assertThat(after).containsOnlyKeys("python-basics", "python-oop-and-modules");
        assertThat(after.get("python-basics").getStatus()).isEqualTo(ProgressStatus.VALIDATED);
        assertThat(after.get("python-oop-and-modules").getStatus()).isEqualTo(ProgressStatus.STARTED);
        authGet("/api/roadmap")
                .andExpect(jsonPath("$.progress.validatedCourses").value(8))
                .andExpect(jsonPath("$.steps[0].courses[0].validatedByPlacement").value(false))
                .andExpect(jsonPath("$.steps[0].courses[2].id").value("python-oop-and-modules"))
                .andExpect(jsonPath("$.steps[0].courses[2].status").value("VALIDATED"))
                .andExpect(jsonPath("$.steps[0].courses[2].validatedByPlacement").value(true));

        // Refait depuis le profil avec un niveau plus bas : les validations par positionnement sont annulées.
        submit(answers("ml-engineer", 0, 0, 0, 0))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.level.id").value("BEGINNER"))
                .andExpect(jsonPath("$.placementValidatedCourses").isEmpty())
                .andExpect(jsonPath("$.startingPoint.courseId").value("python-data-structures"));
        Map<String, CourseProgress> retaken = progressByCourse();
        assertThat(retaken).containsOnlyKeys("python-basics", "python-oop-and-modules");
        assertThat(retaken.get("python-basics").getStatus()).isEqualTo(ProgressStatus.VALIDATED);
        assertThat(retaken.get("python-oop-and-modules").getStatus()).isEqualTo(ProgressStatus.STARTED);
        assertThat(resultRepository.count()).isEqualTo(1);
        authGet("/api/placement").andExpect(jsonPath("$.level.id").value("BEGINNER"));
        authGet("/api/roadmap")
                .andExpect(jsonPath("$.steps[1].status").value("LOCKED"))
                .andExpect(jsonPath("$.steps[0].courses[2].status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.progress.validatedCourses").value(1));
    }

    @Test
    void examValidationAfterPlacementKeepsTheCourseValidatedAfterARetake() throws Exception {
        submit(answers("ml-engineer", 5, 0, 0, 0)).andExpect(status().isOk());
        progressService.validateByExam(userId, "python-basics");
        authGet("/api/roadmap")
                .andExpect(jsonPath("$.steps[0].courses[0].validatedByPlacement").value(false))
                .andExpect(jsonPath("$.steps[0].courses[1].validatedByPlacement").value(true));
        submit(answers("ml-engineer", 0, 0, 0, 0)).andExpect(status().isOk());
        authGet("/api/roadmap")
                .andExpect(jsonPath("$.steps[0].courses[0].status").value("VALIDATED"))
                .andExpect(jsonPath("$.steps[0].courses[1].status").value("AVAILABLE"))
                .andExpect(jsonPath("$.progress.validatedCourses").value(1));
    }

    @Test
    void aRestoredBackupInTheLegacyProgressFormatIsConvertedAtStartupInsteadOfBlockingIt() throws Exception {
        // Story #96 : plus de démarrage refusé (ni de version ancienne à lancer) : conversion indexée et idempotente.
        org.assertj.core.api.Assertions.assertThat(legacyRepair.repair()).as("base courante : rien à faire").isZero();
        java.util.List<String> indexNames = mongoTemplate.getCollection("course_progress").listIndexes()
                .map(d -> d.getString("name")).into(new java.util.ArrayList<>());
        org.assertj.core.api.Assertions.assertThat(indexNames).as("contrôle indexé (story #91)")
                .contains(LegacyProgressFormatRepair.SOURCE_INDEX, LegacyProgressFormatRepair.STATUS_BEFORE_PLACEMENT_INDEX);
        var raw = mongoTemplate.getCollection("course_progress");
        raw.insertOne(new Document("userId", userId).append("courseId", "python-basics").append("status", "VALIDATED")
                .append("source", "PLACEMENT")); // validé par positionnement, jamais commencé => supprimé
        raw.insertOne(new Document("userId", userId).append("courseId", "python-data-structures").append("status", "VALIDATED")
                .append("source", "PLACEMENT").append("statusBeforePlacement", "STARTED")); // statut antérieur rétabli
        raw.insertOne(new Document("userId", userId).append("courseId", "math-calculus").append("status", "STARTED")
                .append("source", "LEARNING")); // format courant portant encore le champ
        org.assertj.core.api.Assertions.assertThat(legacyRepair.hasLegacyDocuments()).isTrue();

        org.assertj.core.api.Assertions.assertThat(legacyRepair.repair()).isEqualTo(3);
        org.assertj.core.api.Assertions.assertThat(legacyRepair.hasLegacyDocuments()).isFalse();
        org.assertj.core.api.Assertions.assertThat(raw.countDocuments(new Document("userId", userId)
                .append("courseId", "python-basics"))).isZero();
        Document data = raw.find(new Document("userId", userId).append("courseId", "python-data-structures")).first();
        org.assertj.core.api.Assertions.assertThat(data.getString("status")).isEqualTo("STARTED");
        org.assertj.core.api.Assertions.assertThat(data).doesNotContainKeys("source", "statusBeforePlacement");
        org.assertj.core.api.Assertions.assertThat(raw.find(new Document("userId", userId)
                .append("courseId", "math-calculus")).first()).doesNotContainKey("source");
        // L'API relit la progression convertie sans erreur.
        authGet("/api/roadmap").andExpect(status().isOk());
        org.assertj.core.api.Assertions.assertThat(legacyRepair.repair()).as("idempotente").isZero();
        raw.deleteMany(new Document("userId", userId));
    }

    @Test
    void invalidAnswersAreRejectedWithoutChangingAnything() throws Exception {
        Map<String, String> incomplete = new java.util.HashMap<>(answers("llm-apps", 5, 5, 5, 5));
        incomplete.remove("ml-clustering");
        submit(incomplete)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid placement answers."))
                .andExpect(jsonPath("$.errors.ml-clustering").value("Please answer this question."));
        mvc.perform(post("/api/placement").cookie(Sessions.cookie(token))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.answers").value("Answers are required."));
        assertThat(progressRepository.findByUserId(userId)).isEmpty();
        assertThat(resultRepository.count()).isZero();
    }
}
