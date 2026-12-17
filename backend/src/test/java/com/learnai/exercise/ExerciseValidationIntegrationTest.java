package com.learnai.exercise;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.course.CourseContentRepository;
import com.learnai.course.CourseReading;
import com.learnai.course.CourseReadingRepository;
import com.learnai.course.CourseSection;
import com.learnai.i18n.LocalizedText;
import com.learnai.progress.CourseProgress;
import com.learnai.progress.CourseProgressRepository;
import com.learnai.roadmap.ProgressStatus;
import com.learnai.support.Accounts;
import com.learnai.support.RecordingMailer;
import com.learnai.support.Sessions;
import com.learnai.support.SharedContextIntegrationTest;
import com.learnai.user.UserRepository;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Story #251 : bouton « Validate » ({@code POST /api/exercises/{id}/validate}) : tests cachés passés dans le service
 * d'exécution, résultat lu SEULEMENT dans la ligne signée par le jeton de la validation (faux succès ignoré),
 * libellés dans la langue de l'apprenant (repli anglais), rien de secret dans la réponse, réussite enregistrée UNE
 * fois dans CourseProgress (cours validé, tableau de bord), succès forgé côté client refusé, service indisponible,
 * quota partagé avec « Run ». Faux service d'exécution ({@link PythonRunService#useClient}) qui reçoit le jeton et
 * fabrique la sortie du harnais ; le harnais réel est testé par {@code python-runner/tests/test_validate.py}.
 */
class ExerciseValidationIntegrationTest extends SharedContextIntegrationTest {

    private static final String COURSE = "python-data-structures";
    private static final String EXERCISE = "word-frequencies";
    private static final String MARKER = ValidationReport.MARKER;
    private static final String SECRET_NAME = "secret_validation_probe";
    private static final String SECRET_CODE = "def test_secret_validation_probe():\n"
            + "    assert word_frequencies('zz zz') == {'zz': 2}\n";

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
    private CourseContentRepository contents;
    @Autowired
    private CourseReadingRepository readings;
    @Autowired
    private ExerciseHiddenTestsRepository hidden;
    @Autowired
    private PythonRunService service;
    @Autowired
    private MongoTemplate mongo;

    private PythonRunClient original;
    private FakeRunner runner;
    private String userId;
    private String token;

    /** Faux service : la sortie est calculée d'après le jeton reçu (comme le vrai harnais). */
    static class FakeRunner implements PythonRunClient {
        volatile Function<String, PythonRunOutcome> answer = token -> signed(token, "PASSED", "PASSED", "PASSED", "PASSED");
        volatile boolean healthy = true;
        final List<Map<String, Object>> validations = new ArrayList<>();
        final List<String> runs = new ArrayList<>();

        @Override
        public synchronized PythonRunOutcome run(String code) {
            runs.add(code);
            return new PythonRunOutcome("OK", 0, "", "", false, false, 1);
        }

        @Override
        public synchronized PythonRunOutcome validate(String code, List<String> tests, String token, int ms) {
            Map<String, Object> call = new LinkedHashMap<>();
            call.put("code", code);
            call.put("tests", tests);
            call.put("token", token);
            call.put("ms", ms);
            validations.add(call);
            return answer.apply(token);
        }

        @Override
        public boolean available() {
            return healthy;
        }
    }

    static PythonRunOutcome signed(String token, String load, String... tests) {
        String list = String.join(",", java.util.Arrays.stream(tests).map(t -> "\"" + t + "\"").toList());
        return new PythonRunOutcome("OK", 0, MARKER + " " + token + " {\"load\":\"" + load + "\",\"tests\":[" + list
                + "]}\n", "", false, false, 40);
    }

    @BeforeEach
    void setUp() throws Exception {
        users.deleteAll();
        progress.deleteAll();
        readings.deleteAll();
        hidden.deleteAll();
        mongo.dropCollection(CodeRunAttempt.class);
        runner = new FakeRunner();
        original = service.useClient(runner);
        MvcResult registered = Accounts.register(mvc, mailer, "ada-validate@example.com", "secret123456");
        userId = json.readTree(registered.getResponse().getContentAsString()).at("/user/id").asText();
        token = Sessions.token(registered);
    }

    @AfterEach
    void restore() {
        service.useClient(original);
        hidden.deleteAll();
        progress.deleteAll();
        mongo.dropCollection(CodeRunAttempt.class);
    }

    private void hiddenTests() {
        hidden.save(new ExerciseHiddenTests(COURSE, EXERCISE, List.of(
                new CodeExercise.HiddenTest("empty_text", new LocalizedText("An empty text gives no word",
                        "Un texte vide ne donne aucun mot"), "def test_empty_text():\n    assert word_frequencies('') == {}\n"),
                new CodeExercise.HiddenTest(SECRET_NAME, new LocalizedText("Repeated words are counted", null),
                        SECRET_CODE),
                new CodeExercise.HiddenTest("case", new LocalizedText("Case is ignored", "La casse est ignorée"),
                        "def test_case():\n    assert word_frequencies('A a') == {'a': 2}\n")),
                Instant.now(), "admin@example.com"));
    }

    private void readEverySection() {
        List<Integer> orders = contents.findById(COURSE).orElseThrow().getSections().stream()
                .map(CourseSection::order).toList();
        readings.save(new CourseReading(CourseReading.key(userId, COURSE), userId, COURSE, orders, Instant.now()));
    }

    private ResultActions validate(Object body, String language) throws Exception {
        var request = post("/api/exercises/" + EXERCISE + "/validate").cookie(Sessions.cookie(token))
                .contentType(MediaType.APPLICATION_JSON).characterEncoding(StandardCharsets.UTF_8)
                .content(json.writeValueAsString(body));
        if (language != null) {
            request.header("X-Content-Language", language);
        }
        return mvc.perform(request);
    }

    private ResultActions validate(String code) throws Exception {
        return validate(Map.of("code", code), null);
    }

    private JsonNode body(ResultActions actions) throws Exception {
        return json.readTree(actions.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private CourseProgress progressDoc() {
        return progress.findByUserIdAndCourseId(userId, COURSE).orElse(null);
    }

    private JsonNode exerciseView() throws Exception {
        return body(mvc.perform(get("/api/exams/" + COURSE + "/exercise").cookie(Sessions.cookie(token)))
                .andExpect(status().isOk()));
    }

    @Test
    void anExerciseWithoutHiddenTestsHasNoValidateButtonAndRefusesAValidation() throws Exception {
        readEverySection();
        JsonNode view = exerciseView();
        assertThat(view.at("/validation/available").asBoolean()).isFalse();
        assertThat(view.at("/validation/testCount").asInt()).isZero();
        validate("x = 1\n").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CODE_VALIDATION_NOT_AVAILABLE"));
        assertThat(runner.validations).isEmpty();
        // le fonctionnement de #61 (Run the tests, bac à sable) reste là
        assertThat(view.path("tests")).isNotEmpty();
    }

    @Test
    void theValidationIsProtectedLikeTheExercise() throws Exception {
        hiddenTests();
        mvc.perform(post("/api/exercises/" + EXERCISE + "/validate").contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"x\"}")).andExpect(status().isUnauthorized());
        validate("x = 1\n").andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("COURSE_NOT_READ"));
        assertThat(runner.validations).isEmpty();
    }

    @Test
    void allHiddenTestsPassedAreRecordedOnceInCourseProgressAndShownOnTheDashboard() throws Exception {
        hiddenTests();
        readEverySection();
        JsonNode view = exerciseView();
        assertThat(view.at("/validation/available").asBoolean()).isTrue();
        assertThat(view.at("/validation/testCount").asInt()).isEqualTo(3);
        assertThat(view.at("/validation/runnerAvailable").asBoolean()).isTrue();
        assertThat(view.at("/validation/passedAt").isNull()).isTrue();
        int before = body(mvc.perform(get("/api/dashboard").cookie(Sessions.cookie(token))))
                .at("/courses/validatedCourses").asInt();

        String code = "def word_frequencies(text):\n    return {}\n";
        JsonNode first = body(validate(code).andExpect(status().isOk()));
        assertThat(first.path("status").asText()).isEqualTo("PASSED");
        assertThat(first.path("passedTests").asInt()).isEqualTo(3);
        assertThat(first.path("recorded").asBoolean()).isTrue();
        assertThat(first.path("courseValidated").asBoolean()).isTrue();
        assertThat(first.at("/tests/0/label").asText()).isEqualTo("An empty text gives no word");
        assertThat(first.at("/tests/0/passed").asBoolean()).isTrue();
        assertThat(first.at("/tests/0/error").isNull()).isTrue();
        // le service a reçu le code, le code des tests cachés dans l'ordre et un jeton aléatoire de 256 bits
        Map<String, Object> call = runner.validations.get(0);
        assertThat(call.get("code")).isEqualTo(code);
        assertThat((List<?>) call.get("tests")).hasSize(3).element(1).isEqualTo(SECRET_CODE);
        assertThat((String) call.get("token")).matches("[0-9a-f]{64}");
        assertThat(call.get("ms")).isEqualTo(2000);

        CourseProgress saved = progressDoc();
        assertThat(saved.getStatus()).isEqualTo(ProgressStatus.VALIDATED);
        assertThat(saved.getExercisePassedAt()).isNotNull();
        assertThat(saved.getExercisePassedId()).isEqualTo(EXERCISE);
        Instant passedAt = saved.getExercisePassedAt();
        Instant validatedAt = saved.getUpdatedAt();
        assertThat(body(mvc.perform(get("/api/dashboard").cookie(Sessions.cookie(token))))
                .at("/courses/validatedCourses").asInt()).isEqualTo(before + 1);
        JsonNode roadmap = body(mvc.perform(get("/api/roadmap").cookie(Sessions.cookie(token))));
        assertThat(roadmap.toString()).contains("\"id\":\"" + COURSE + "\"");
        assertThat(roadmap.findValues("courses").stream().flatMap(c -> java.util.stream.StreamSupport.stream(
                c.spliterator(), false)).filter(c -> COURSE.equals(c.path("id").asText()))
                .findFirst().orElseThrow().path("status").asText()).isEqualTo("VALIDATED");

        // deuxième et troisième validations réussies : rien n'est réécrit
        JsonNode again = body(validate(code).andExpect(status().isOk()));
        validate(code).andExpect(status().isOk());
        assertThat(again.path("status").asText()).isEqualTo("PASSED");
        assertThat(again.path("recorded").asBoolean()).isFalse();
        assertThat(again.path("courseValidated").asBoolean()).isFalse();
        assertThat(Instant.parse(again.path("exercisePassedAt").asText())).isEqualTo(passedAt);
        assertThat(progressDoc().getExercisePassedAt()).isEqualTo(passedAt);
        assertThat(progressDoc().getUpdatedAt()).isEqualTo(validatedAt);
        assertThat(mongo.getCollection("course_progress").countDocuments(
                new org.bson.Document("userId", userId).append("courseId", COURSE))).isEqualTo(1);
        assertThat(exerciseView().at("/validation/passedAt").isNull()).isFalse();
    }

    @Test
    void labelsAreGivenInTheLearnersLanguageWithAnEnglishFallback() throws Exception {
        hiddenTests();
        readEverySection();
        JsonNode result = body(validate(Map.of("code", "x = 1\n"), "fr").andExpect(status().isOk())
                .andExpect(header().string("X-Content-Fallback", org.hamcrest.Matchers.notNullValue())));
        assertThat(result.at("/tests/0/label").asText()).isEqualTo("Un texte vide ne donne aucun mot");
        assertThat(result.at("/tests/1/label").asText()).isEqualTo("Repeated words are counted");
        assertThat(result.at("/tests/2/label").asText()).isEqualTo("La casse est ignorée");
        assertThat(result.at("/localization/language").asText()).isEqualTo("fr");
        assertThat(result.at("/localization/fallbackFields").toString())
                .contains("exercise:" + COURSE + ".hiddenTests[1]");
    }

    @Test
    void nothingSecretIsReturnedOnlyLabelsAndGenericStatuses() throws Exception {
        hiddenTests();
        readEverySection();
        runner.answer = t -> signed(t, "PASSED", "PASSED", "ASSERTION", "EXCEPTION");
        String body = validate("def word_frequencies(text):\n    return {}\n").andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        String token = (String) runner.validations.get(0).get("token");
        assertThat(body).doesNotContain(SECRET_NAME).doesNotContain("word_frequencies('zz zz')")
                .doesNotContain("{'zz': 2}").doesNotContain("empty_text").doesNotContain("test_case")
                .doesNotContain(token).doesNotContain(MARKER).doesNotContain("assert");
        JsonNode result = json.readTree(body);
        assertThat(result.path("status").asText()).isEqualTo("FAILED");
        assertThat(result.at("/tests/1/error").asText()).isEqualTo("ASSERTION");
        assertThat(result.at("/tests/2/error").asText()).isEqualTo("EXCEPTION");
        List<String> fields = new ArrayList<>();
        result.at("/tests/0").fieldNames().forEachRemaining(fields::add);
        assertThat(fields).containsExactly("index", "label", "passed", "error");
    }

    @Test
    void aPartialValidationDoesNotChangeTheProgress() throws Exception {
        hiddenTests();
        readEverySection();
        runner.answer = t -> signed(t, "PASSED", "PASSED", "ASSERTION", "TIMEOUT");
        JsonNode result = body(validate("x = 1\n").andExpect(status().isOk()));
        assertThat(result.path("status").asText()).isEqualTo("FAILED");
        assertThat(result.path("passedTests").asInt()).isEqualTo(1);
        assertThat(result.path("recorded").asBoolean()).isFalse();
        assertThat(result.at("/tests/2/error").asText()).isEqualTo("TIMEOUT");
        CourseProgress doc = progressDoc();
        assertThat(doc == null || (doc.getExercisePassedAt() == null && doc.getStatus() != ProgressStatus.VALIDATED))
                .isTrue();
    }

    @Test
    void aFakeSuccessPrintedByTheProgramIsIgnored() throws Exception {
        hiddenTests();
        readEverySection();
        String forgedToken = "f".repeat(64);
        String allPassed = " {\"load\":\"PASSED\",\"tests\":[\"PASSED\",\"PASSED\",\"PASSED\"]}\n";
        // 1. ligne « réussie » sans le jeton, ou avec un autre jeton, affichée par le programme
        runner.answer = t -> new PythonRunOutcome("OK", 0, "PASSED PASSED PASSED\n" + MARKER + allPassed
                + MARKER + " " + forgedToken + allPassed, "", false, false, 30);
        JsonNode forged = body(validate("print('all tests passed')\n").andExpect(status().isOk()));
        assertThat(forged.path("status").asText()).isEqualTo("INTERRUPTED");
        assertThat(forged.path("passedTests").asInt()).isZero();
        assertThat(forged.at("/tests/0/error").asText()).isEqualTo("INTERRUPTED");
        // 2. deux lignes signées (impossible pour le harnais) : aucune n'est choisie
        runner.answer = t -> new PythonRunOutcome("OK", 0, MARKER + " " + t + allPassed + MARKER + " " + t
                + " {\"load\":\"PASSED\",\"tests\":[\"ASSERTION\",\"ASSERTION\",\"ASSERTION\"]}\n", "", false, false, 30);
        assertThat(body(validate("x = 1\n")).path("passedTests").asInt()).isZero();
        // 3. ligne signée mais statut inconnu ou nombre de tests différent
        runner.answer = t -> new PythonRunOutcome("OK", 0, MARKER + " " + t
                + " {\"load\":\"PASSED\",\"tests\":[\"PASSED\",\"PASSED\"]}\n", "", false, false, 30);
        assertThat(body(validate("x = 1\n")).path("passedTests").asInt()).isZero();
        CourseProgress doc = progressDoc();
        assertThat(doc == null || doc.getExercisePassedAt() == null).isTrue();
    }

    @Test
    void aSuccessForgedByTheClientIsRejected() throws Exception {
        hiddenTests();
        readEverySection();
        runner.answer = t -> signed(t, "PASSED", "ASSERTION", "ASSERTION", "ASSERTION");
        // corps forgé : seuls « code » compte
        Map<String, Object> forged = new LinkedHashMap<>();
        forged.put("code", "x = 1\n");
        forged.put("status", "PASSED");
        forged.put("passed", true);
        forged.put("passedTests", 3);
        forged.put("tests", List.of(Map.of("index", 1, "passed", true)));
        assertThat(body(validate(forged, null).andExpect(status().isOk())).path("status").asText()).isEqualTo("FAILED");
        // requête de progression envoyée directement : seule la section compte
        mvc.perform(put("/api/progress/" + COURSE).cookie(Sessions.cookie(token)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"section\":1,\"status\":\"VALIDATED\",\"exercisePassedAt\":\"2026-01-01T00:00:00Z\","
                        + "\"exercisePassedId\":\"" + EXERCISE + "\"}")).andExpect(status().isOk());
        mvc.perform(post("/api/courses/" + COURSE + "/start").cookie(Sessions.cookie(token))
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"VALIDATED\"}"))
                .andExpect(status().isOk());
        CourseProgress doc = progressDoc();
        assertThat(doc.getStatus()).isNotEqualTo(ProgressStatus.VALIDATED);
        assertThat(doc.getExercisePassedAt()).isNull();
        // aucune route ne permet d'écrire la réussite
        for (String path : List.of("/api/exercises/" + EXERCISE + "/passed", "/api/progress/" + COURSE + "/exercise",
                "/api/exercises/" + EXERCISE + "/validation")) {
            int code = mvc.perform(post(path).cookie(Sessions.cookie(token)).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"passed\":true}")).andReturn().getResponse().getStatus();
            assertThat(code).as(path).isIn(404, 405);
        }
        assertThat(progressDoc().getExercisePassedAt()).isNull();
    }

    @Test
    void errorsInTheLearnersCodeFailTheTestsWithoutChangingTheProgress() throws Exception {
        hiddenTests();
        readEverySection();
        runner.answer = t -> signed(t, "SYNTAX_ERROR", "SYNTAX_ERROR", "SYNTAX_ERROR", "SYNTAX_ERROR");
        JsonNode syntax = body(validate("def f(:\n"));
        assertThat(syntax.path("status").asText()).isEqualTo("SYNTAX_ERROR");
        assertThat(syntax.at("/tests/0/error").asText()).isEqualTo("SYNTAX_ERROR");
        runner.answer = t -> signed(t, "EXCEPTION", "EXCEPTION", "EXCEPTION", "EXCEPTION");
        assertThat(body(validate("1/0\n")).path("status").asText()).isEqualTo("LOAD_ERROR");
        runner.answer = t -> new PythonRunOutcome("TIMEOUT", null, "", "", false, false, 10_000);
        JsonNode timeout = body(validate("while True: pass\n"));
        assertThat(timeout.path("status").asText()).isEqualTo("TIMEOUT");
        assertThat(timeout.at("/tests/2/error").asText()).isEqualTo("TIMEOUT");
        runner.answer = t -> new PythonRunOutcome("MEMORY_LIMIT", 137, "", "", false, false, 300);
        JsonNode memory = body(validate("x = 'a' * 10**10\n"));
        assertThat(memory.path("status").asText()).isEqualTo("MEMORY_LIMIT");
        assertThat(memory.at("/tests/0/error").asText()).isEqualTo("MEMORY_LIMIT");
        CourseProgress doc = progressDoc();
        assertThat(doc == null || doc.getExercisePassedAt() == null).isTrue();
    }

    @Test
    void anUnavailableRunnerDisablesTheButtonAndKeepsAPreviousSuccess() throws Exception {
        hiddenTests();
        readEverySection();
        validate("x = 1\n").andExpect(status().isOk());
        Instant passedAt = progressDoc().getExercisePassedAt();
        runner.healthy = false;
        runner.answer = t -> PythonRunOutcome.unavailable();
        JsonNode view = exerciseView();
        assertThat(view.at("/validation/runnerAvailable").asBoolean()).isFalse();
        assertThat(view.at("/validation/passedAt").asText()).isNotBlank();
        assertThat(view.path("prompt").asText()).isNotBlank();
        validate("x = 1\n").andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("CODE_RUNNER_UNAVAILABLE"));
        runner.answer = t -> PythonRunOutcome.busy();
        validate("x = 1\n").andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("CODE_RUNNER_BUSY"));
        assertThat(progressDoc().getExercisePassedAt()).isEqualTo(passedAt);
        assertThat(progressDoc().getStatus()).isEqualTo(ProgressStatus.VALIDATED);
    }

    @Test
    void theValidationSharesTheQuotaOfRunAndRefusesInvalidCodeWithoutCallingTheRunner() throws Exception {
        hiddenTests();
        readEverySection();
        validate("").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldCodes.code").value("CODE_EXERCISE_CODE_REQUIRED"));
        validate("x".repeat(20_001)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldCodes.code").value("CODE_RUN_CODE_TOO_LARGE"));
        assertThat(runner.validations).isEmpty();
        for (int i = 0; i < 9; i++) {
            mvc.perform(post("/api/exercises/" + EXERCISE + "/run").cookie(Sessions.cookie(token))
                    .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"print(1)\"}"))
                    .andExpect(status().isOk());
        }
        validate("x = 1\n").andExpect(status().isOk());
        validate("x = 1\n").andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("CODE_RUN_RATE_LIMITED"))
                .andExpect(header().exists("Retry-After"));
        assertThat(runner.validations).hasSize(1);
    }

    @Test
    void storyTwoSixtyThreeAValidationRefusedByABusyRunnerIsNotCounted() throws Exception {
        hiddenTests();
        readEverySection();
        runner.answer = t -> PythonRunOutcome.busy();
        for (int i = 0; i < 12; i++) {
            validate("x = 1\n").andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.code").value("CODE_RUNNER_BUSY"));
        }
        assertThat(service.limiterCount(userId)).isZero();
    }
}
