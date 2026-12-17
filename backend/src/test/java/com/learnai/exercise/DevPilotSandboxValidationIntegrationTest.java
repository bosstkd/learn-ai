package com.learnai.exercise;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.course.CourseContentRepository;
import com.learnai.course.CourseReading;
import com.learnai.course.CourseReadingRepository;
import com.learnai.course.CourseSection;
import com.learnai.i18n.LocalizedText;
import com.learnai.progress.CourseProgressRepository;
import com.learnai.roadmap.ProgressStatus;
import com.learnai.support.Accounts;
import com.learnai.support.RecordingMailer;
import com.learnai.support.Sessions;
import com.learnai.support.SharedContextIntegrationTest;
import com.learnai.user.UserRepository;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Story #264 : environnement DevPilot SANS socket Docker. runner-service y répond « indisponible » (aucun moteur) ;
 * avec {@code CODE_ENGINE=auto} (valeur de {@code docker-compose.devpilot.yml}), « Validate » et « Run » passent par
 * le VRAI bac à sable ({@code sandbox/sandbox_server.py}, lancé ici sur une file temporaire, comme le service
 * {@code sandbox} du compose) : le bouton est ACTIF ({@code runnerAvailable}), le code est vraiment exécuté contre les
 * tests cachés, la réussite est enregistrée et l'échec ne l'est pas. Sauté si {@code python3} est absent.
 */
class DevPilotSandboxValidationIntegrationTest extends SharedContextIntegrationTest {

    private static final String COURSE = "python-data-structures";
    private static final String EXERCISE = "word-frequencies";
    private static final Path SERVER = Path.of("..", "sandbox", "sandbox_server.py").toAbsolutePath().normalize();

    private static Path queue;
    private static Process sandbox;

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
    private CodeExerciseCatalog catalog;
    @Autowired
    private PythonRunService service;
    @Autowired
    private MongoTemplate mongo;

    private PythonRunClient original;
    private String userId;
    private String token;

    @BeforeAll
    static void startTheRealSandbox() throws Exception {
        Assumptions.assumeTrue(python3Available(), "python3 absent");
        Assumptions.assumeTrue(Files.isRegularFile(SERVER), "sandbox/sandbox_server.py absent");
        queue = Files.createTempDirectory("learnai-devpilot-sandbox-");
        sandbox = new ProcessBuilder("python3", "-I", SERVER.toString(), "--dir", queue.toString(),
                "--isolation", "auto", "--workers", "2")
                .redirectErrorStream(true).redirectOutput(queue.resolveSibling(queue.getFileName() + ".log").toFile())
                .start();
        long deadline = System.currentTimeMillis() + 20_000;
        while (!Files.exists(queue.resolve("heartbeat"))) {
            if (!sandbox.isAlive() || System.currentTimeMillis() > deadline) {
                throw new IllegalStateException("the sandbox did not start: "
                        + Files.readString(queue.resolveSibling(queue.getFileName() + ".log")));
            }
            Thread.sleep(50);
        }
    }

    @AfterAll
    static void stopTheSandbox() throws Exception {
        if (sandbox != null) {
            sandbox.destroy();
            sandbox.waitFor();
        }
        if (queue != null) {
            Files.deleteIfExists(queue.resolveSibling(queue.getFileName() + ".log"));
            try (Stream<Path> files = Files.walk(queue)) {
                files.sorted(Comparator.reverseOrder()).map(Path::toFile).forEach(File::delete);
            }
        }
    }

    private static boolean python3Available() {
        try {
            return new ProcessBuilder("python3", "--version").start().waitFor() == 0;
        } catch (IOException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    @BeforeEach
    void setUp() throws Exception {
        users.deleteAll();
        progress.deleteAll();
        readings.deleteAll();
        hidden.deleteAll();
        mongo.dropCollection(CodeRunAttempt.class);
        // Câblage de docker-compose.devpilot.yml : runner-service sans moteur Docker + CODE_ENGINE=auto.
        SandboxQueueRunner queueRunner = new SandboxQueueRunner(queue, json, Clock.systemUTC(),
                Duration.ofSeconds(15));
        PythonRunClient devPilot = PythonRunConfig.pythonRunClientFor(CodeEngine.AUTO, PythonRunClient.UNAVAILABLE,
                new SandboxPythonRunClient(queueRunner, Duration.ofSeconds(10)));
        original = service.useClient(devPilot);
        MvcResult registered = Accounts.register(mvc, mailer, "devpilot-validate@example.com", "secret123456");
        userId = json.readTree(registered.getResponse().getContentAsString()).at("/user/id").asText();
        token = Sessions.token(registered);
        hidden.save(new ExerciseHiddenTests(COURSE, EXERCISE, List.of(
                new CodeExercise.HiddenTest("empty_text", new LocalizedText("An empty text gives no word", null),
                        "def test_empty_text():\n    assert word_frequencies('') == {}\n"),
                new CodeExercise.HiddenTest("case", new LocalizedText("Case is ignored", null),
                        "def test_case():\n    assert word_frequencies('A a') == {'a': 2}\n")),
                Instant.now(), "admin@example.com"));
        List<Integer> orders = contents.findById(COURSE).orElseThrow().getSections().stream()
                .map(CourseSection::order).toList();
        readings.save(new CourseReading(CourseReading.key(userId, COURSE), userId, COURSE, orders, Instant.now()));
    }

    @AfterEach
    void restore() {
        service.useClient(original);
        hidden.deleteAll();
        progress.deleteAll();
        mongo.dropCollection(CodeRunAttempt.class);
    }

    private JsonNode body(ResultActions actions) throws Exception {
        return json.readTree(actions.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private ResultActions post(String action, String code) throws Exception {
        return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(
                "/api/exercises/" + EXERCISE + "/" + action).cookie(Sessions.cookie(token))
                .contentType(MediaType.APPLICATION_JSON).characterEncoding(StandardCharsets.UTF_8)
                .content(json.writeValueAsString(Map.of("code", code))));
    }

    @Test
    void withoutDockerSocketValidateIsEnabledAndReallyRunsTheHiddenTestsInTheSandbox() throws Exception {
        JsonNode view = body(mvc.perform(get("/api/exams/" + COURSE + "/exercise").cookie(Sessions.cookie(token)))
                .andExpect(status().isOk()));
        assertThat(view.at("/validation/available").asBoolean()).isTrue();
        assertThat(view.at("/validation/runnerAvailable").asBoolean())
                .as("Validate must be enabled in DevPilot (sandbox fallback)").isTrue();

        JsonNode failed = body(post("validate", "def word_frequencies(text):\n    return {'a': 1}\n")
                .andExpect(status().isOk()));
        assertThat(failed.path("status").asText()).isEqualTo("FAILED");
        assertThat(failed.path("passedTests").asInt()).isZero();
        assertThat(failed.path("recorded").asBoolean()).isFalse();
        assertThat(progress.findByUserIdAndCourseId(userId, COURSE)
                .map(p -> p.getExercisePassedAt()).orElse(null)).isNull();

        String solution = catalog.findById(EXERCISE).orElseThrow().solution();
        JsonNode passed = body(post("validate", solution).andExpect(status().isOk()));
        assertThat(passed.path("status").asText()).isEqualTo("PASSED");
        assertThat(passed.path("passedTests").asInt()).isEqualTo(2);
        assertThat(passed.path("recorded").asBoolean()).isTrue();
        assertThat(progress.findByUserIdAndCourseId(userId, COURSE).orElseThrow().getStatus())
                .isEqualTo(ProgressStatus.VALIDATED);
    }

    @Test
    void withoutDockerSocketRunAlsoExecutesTheCodeInTheSandbox() throws Exception {
        JsonNode run = body(post("run", "print('hello devpilot')\n").andExpect(status().isOk()));
        assertThat(run.path("status").asText()).isEqualTo("OK");
        assertThat(run.path("stdout").asText()).contains("hello devpilot");
    }

    @Test
    void storyTwoSixtyFiveARuntimeErrorPointsToTheLineInsideTheFunction() throws Exception {
        // story #265 : exception levée dans une fonction => ligne de la FONCTION (3), pas de l'appel (5)
        JsonNode run = body(post("run", "def ratio(a, b):\n    total = a + b\n    return a / (b - b)\n\n"
                + "print(ratio(1, 2))\n").andExpect(status().isOk()));
        assertThat(run.path("status").asText()).isEqualTo("RUNTIME_ERROR");
        assertThat(run.at("/error/type").asText()).isEqualTo("ZeroDivisionError");
        assertThat(run.at("/error/line").asInt()).isEqualTo(3);
        assertThat(run.path("stderr").asText()).contains("File \"<learner>\", line 5, in <module>")
                .contains("File \"<learner>\", line 3, in ratio");
    }
}
