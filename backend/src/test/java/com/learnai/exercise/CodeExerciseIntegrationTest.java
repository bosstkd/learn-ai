package com.learnai.exercise;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.course.CourseContentRepository;
import com.learnai.course.CourseReading;
import com.learnai.course.CourseReadingRepository;
import com.learnai.course.CourseSection;
import com.learnai.exam.ExamBank;
import com.learnai.progress.CourseProgressRepository;
import com.learnai.roadmap.RoadmapService;
import com.learnai.support.Accounts;
import com.learnai.support.RecordingMailer;
import com.learnai.support.Sessions;
import com.learnai.support.SharedContextIntegrationTest;
import com.learnai.user.UserRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Story #61 : exercice de code noté d'un examen. Accès comme l'examen, code des tests et solution jamais servis,
 * résultat = tests passés sur le total, meilleur score et dernier code conservés, délai de 10 s transmis au bac à
 * sable, bac à sable arrêté/saturé = 503, une exécution à la fois par apprenant. Faux bac à sable
 * ({@link CodeExerciseService#useRunner}) : le vrai est testé par sandbox/tests (Python) et
 * {@link SandboxQueueRunnerTest}.
 */
class CodeExerciseIntegrationTest extends SharedContextIntegrationTest {

    private static final String COURSE = "python-data-structures";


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
    private CodeExerciseResultRepository results;

    @Autowired
    private CodeExerciseService service;

    @Autowired
    private CodeExerciseCatalog catalog;

    @Autowired
    private RoadmapService roadmaps;

    @Autowired
    private ExamBank exams;

    private CodeRunner original;
    private FakeRunner sandbox;
    private String userId;
    private String token;

    /** Faux bac à sable : renvoie `passed` tests réussis sur le total et note les demandes reçues. */
    static class FakeRunner implements CodeRunner {
        volatile boolean available = true;
        volatile int passed;
        volatile CountDownLatch hold;
        final List<String> codes = new ArrayList<>();
        final List<Duration> timeouts = new ArrayList<>();
        final List<List<CodeExercise.Test>> tests = new ArrayList<>();

        @Override
        public boolean available() {
            return available;
        }

        @Override
        public RunReport run(String code, List<CodeExercise.Test> exerciseTests, Duration timeout) {
            if (!available) {
                throw CodeSandboxUnavailableException.unavailable();
            }
            synchronized (this) {
                codes.add(code);
                timeouts.add(timeout);
                tests.add(exerciseTests);
            }
            if (hold != null) {
                try {
                    hold.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            List<TestOutcome> outcomes = new ArrayList<>();
            for (int i = 0; i < exerciseTests.size(); i++) {
                outcomes.add(new TestOutcome(exerciseTests.get(i).name(), i < passed,
                        i < passed ? "" : "The result is not the expected one."));
            }
            return new RunReport(Status.OK, Math.min(passed, exerciseTests.size()), exerciseTests.size(), outcomes,
                    null, "printed\n", false, 42);
        }
    }

    @BeforeEach
    void setUp() throws Exception {
        users.deleteAll();
        progress.deleteAll();
        readings.deleteAll();
        results.deleteAll();
        sandbox = new FakeRunner();
        original = service.useRunner(sandbox);
        MvcResult registered = Accounts.register(mvc, mailer, "grace@example.com", "secret123456");
        userId = json.readTree(registered.getResponse().getContentAsString()).at("/user/id").asText();
        token = Sessions.token(registered);
    }

    @AfterEach
    void restore() {
        service.useRunner(original);
    }

    private void readEverySection(String courseId) {
        List<Integer> orders = contents.findById(courseId).orElseThrow().getSections().stream()
                .map(CourseSection::order).toList();
        readings.save(new CourseReading(CourseReading.key(userId, courseId), userId, courseId, orders, Instant.now()));
    }

    private ResultActions run(String code) throws Exception {
        return mvc.perform(post("/api/exams/" + COURSE + "/exercise/runs").cookie(Sessions.cookie(token))
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("code", code))));
    }

    private JsonNode exercise() throws Exception {
        return json.readTree(mvc.perform(get("/api/exams/" + COURSE + "/exercise").cookie(Sessions.cookie(token)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    @Test
    void everyShippedExerciseBelongsToACourseOfTheRoadmapWithAnExam() {
        assertThat(catalog.all()).isNotEmpty();
        for (CodeExercise exercise : catalog.all()) {
            assertThat(roadmaps.roadmapForCourse(userId, exercise.courseId())).as(exercise.courseId()).isNotNull();
            assertThat(exams.find(exercise.courseId())).as("exam of " + exercise.courseId()).isPresent();
        }
    }

    @Test
    void theExerciseIsProtectedLikeTheExam() throws Exception {
        mvc.perform(get("/api/exams/" + COURSE + "/exercise")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/exams/" + COURSE + "/exercise").cookie(Sessions.cookie(token)))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("COURSE_NOT_READ"))
                .andExpect(jsonPath("$.unreadSections").isArray());
        run("x = 1").andExpect(status().isForbidden());
        // cours verrouillé (prérequis non validés)
        mvc.perform(get("/api/exams/math-linear-algebra/exercise").cookie(Sessions.cookie(token)))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("COURSE_LOCKED"));
        // cours accessible sans exercice
        mvc.perform(get("/api/exams/python-numpy-pandas/exercise").cookie(Sessions.cookie(token)))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CODE_EXERCISE_NOT_FOUND"));
        mvc.perform(get("/api/exams/unknown-course/exercise").cookie(Sessions.cookie(token)))
                .andExpect(status().isNotFound());
        assertThat(sandbox.codes).isEmpty();
    }

    @Test
    void theExerciseShowsTheStarterCodeAndTestNamesButNeverTheTestCodeNorTheSolution() throws Exception {
        readEverySection(COURSE);
        JsonNode exercise = exercise();
        CodeExercise shipped = catalog.find(COURSE).orElseThrow();
        assertThat(exercise.path("exerciseId").asText()).isEqualTo("word-frequencies");
        assertThat(exercise.path("title").asText()).isEqualTo("Count word frequencies");
        assertThat(exercise.path("starterCode").asText()).isEqualTo(shipped.starterCode());
        assertThat(exercise.path("tests")).hasSize(shipped.tests().size());
        assertThat(exercise.path("tests").get(0).asText()).isEqualTo("counts repeated words");
        assertThat(exercise.path("timeoutSeconds").asInt()).isEqualTo(10);
        assertThat(exercise.path("maxCodeLength").asInt()).isEqualTo(CodeExercise.MAX_CODE_LENGTH);
        assertThat(exercise.path("sandboxAvailable").asBoolean()).isTrue();
        assertThat(exercise.path("best").isNull()).isTrue();
        String body = exercise.toString();
        assertThat(body).doesNotContain(shipped.solution().substring(0, 40)).doesNotContain("assert ");
        // contenu bilingue : titre et énoncé dans la langue demandée
        mvc.perform(get("/api/exams/" + COURSE + "/exercise").cookie(Sessions.cookie(token))
                        .header("X-Content-Language", "fr"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.title").value("Compter la fréquence des mots"))
                .andExpect(jsonPath("$.localization.language").value("fr"));
    }

    @Test
    void aRunGivesTheNumberOfPassedTestsOverTheTotalAndKeepsTheBestScore() throws Exception {
        readEverySection(COURSE);
        sandbox.passed = 3;
        run("def word_frequencies(text):\n    return {}\n").andExpect(status().isOk())
                .andExpect(jsonPath("$.passed").value(3)).andExpect(jsonPath("$.total").value(5))
                .andExpect(jsonPath("$.allPassed").value(false)).andExpect(jsonPath("$.status").value("OK"))
                .andExpect(jsonPath("$.tests[0].name").value("counts repeated words"))
                .andExpect(jsonPath("$.tests[0].passed").value(true))
                .andExpect(jsonPath("$.tests[4].passed").value(false))
                .andExpect(jsonPath("$.output").value("printed\n"))
                .andExpect(jsonPath("$.best.passed").value(3));
        // le bac à sable reçoit le code des tests de l'exercice et le délai de 10 s
        assertThat(sandbox.timeouts).containsExactly(Duration.ofSeconds(10));
        assertThat(sandbox.tests.get(0)).isEqualTo(catalog.find(COURSE).orElseThrow().tests());
        sandbox.passed = 1;
        run("worse = True\n").andExpect(status().isOk()).andExpect(jsonPath("$.passed").value(1))
                .andExpect(jsonPath("$.best.passed").value(3));
        JsonNode exercise = exercise();
        assertThat(exercise.path("best").path("passed").asInt()).isEqualTo(3);
        assertThat(exercise.path("last").path("passed").asInt()).isEqualTo(1);
        assertThat(exercise.path("lastCode").asText()).isEqualTo("worse = True\n");
        assertThat(exercise.path("runs").asInt()).isEqualTo(2);
        sandbox.passed = 5;
        run("all good\n").andExpect(jsonPath("$.allPassed").value(true)).andExpect(jsonPath("$.best.passed").value(5));
        assertThat(results.findById(CodeExerciseResult.key(userId, COURSE)).orElseThrow().bestPassed()).isEqualTo(5);
    }

    @Test
    void theExamTellsWhetherItHasACodeExercise() throws Exception {
        readEverySection(COURSE);
        readEverySection("python-numpy-pandas");
        mvc.perform(get("/api/exams/" + COURSE).cookie(Sessions.cookie(token)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.codeExercise").value(true));
        mvc.perform(get("/api/exams/python-numpy-pandas").cookie(Sessions.cookie(token)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.codeExercise").value(false));
    }

    @Test
    void anEmptyOrTooLongCodeIsRefused() throws Exception {
        readEverySection(COURSE);
        run("   ").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("CODE_EXERCISE_INVALID"))
                .andExpect(jsonPath("$.fieldCodes.code").value("CODE_EXERCISE_CODE_REQUIRED"));
        run("x".repeat(CodeExercise.MAX_CODE_LENGTH + 1)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldCodes.code").value("CODE_EXERCISE_CODE_TOO_LONG"))
                .andExpect(jsonPath("$.fieldParams.code.max").value(CodeExercise.MAX_CODE_LENGTH));
        assertThat(sandbox.codes).isEmpty();
    }

    @Test
    void aStoppedSandboxAnswers503WithRetryAfterAndNothingIsRecorded() throws Exception {
        readEverySection(COURSE);
        sandbox.available = false;
        assertThat(exercise().path("sandboxAvailable").asBoolean()).isFalse();
        run("x = 1").andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("CODE_SANDBOX_UNAVAILABLE"))
                .andExpect(header().exists("Retry-After"));
        assertThat(results.count()).isZero();
    }

    @Test
    void aLearnerRunsOneProgramAtATime() throws Exception {
        readEverySection(COURSE);
        sandbox.hold = new CountDownLatch(1);
        Thread first = new Thread(() -> {
            try {
                run("slow = True").andExpect(status().isOk());
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        first.start();
        for (int i = 0; i < 100 && sandbox.codes.isEmpty(); i++) {
            Thread.sleep(20);
        }
        run("second = True").andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("CODE_EXERCISE_RUN_IN_PROGRESS"));
        sandbox.hold.countDown();
        first.join();
        sandbox.hold = null;
        run("third = True").andExpect(status().isOk());
    }

    /**
     * Story #254 : l'exercice NOTÉ passe par runner-service (tests visibles en fonctions de test, mode détaillé, ligne
     * signée) quand il peut exécuter, et la réponse porte le moteur, le code d'issue et le statut de chaque test.
     */
    @Test
    void storyTwoFiftyFourTheGradedRunGoesThroughTheRunnerServiceWithDetailedCodes() throws Exception {
        readEverySection(COURSE);
        List<List<String>> received = new ArrayList<>();
        PythonRunClient runnerService = new PythonRunClient() {
            @Override
            public PythonRunOutcome run(String code) {
                throw new AssertionError("not a free run");
            }

            @Override
            public PythonRunOutcome validate(String code, List<String> tests, String runToken, int testTimeoutMs,
                                             boolean details) {
                assertThat(details).isTrue();
                received.add(tests);
                String statuses = String.join(",", java.util.Collections.nCopies(tests.size() - 1, "\"PASSED\""));
                String messages = String.join(",", java.util.Collections.nCopies(tests.size() - 1, "null"));
                return new PythonRunOutcome("OK", 0, "forged line\n" + ValidationReport.MARKER + " " + runToken
                        + " {\"load\":\"PASSED\",\"tests\":[\"TIMEOUT\"," + statuses + "],\"loadMessage\":null,"
                        + "\"messages\":[null," + messages + "],\"output\":\"hi\\n\",\"outputTruncated\":false}\n",
                        "", false, false, 12);
            }

            @Override
            public boolean available() {
                return true;
            }
        };
        CodeRunner routed = new RoutingCodeRunner(new RunnerCodeRunner(runnerService), sandbox);
        service.useRunner(routed);
        run("def word_frequencies(text):\n    return {}\n").andExpect(status().isOk())
                .andExpect(jsonPath("$.engine").value("runner-service"))
                .andExpect(jsonPath("$.code").value("CODE_RUN_TIMEOUT"))
                .andExpect(jsonPath("$.params.seconds").value(10))
                .andExpect(jsonPath("$.status").value("TIMEOUT"))
                .andExpect(jsonPath("$.passed").value(4))
                .andExpect(jsonPath("$.tests[0].status").value("TIMEOUT"))
                .andExpect(jsonPath("$.tests[1].status").value("PASSED"))
                .andExpect(jsonPath("$.output").value("hi\n"));
        assertThat(received).hasSize(1);
        assertThat(received.get(0).get(0)).startsWith("def test_visible():\n    assert ");
        assertThat(sandbox.codes).isEmpty();
        // runner-service sans moteur Docker : le bac à sable prend le relais
        PythonRunClient down = new PythonRunClient() {
            @Override
            public PythonRunOutcome run(String code) {
                return PythonRunOutcome.unavailable();
            }

            @Override
            public boolean available() {
                return false;
            }
        };
        service.useRunner(new RoutingCodeRunner(new RunnerCodeRunner(down), sandbox));
        sandbox.passed = 5;
        run("def word_frequencies(text):\n    return {}\n").andExpect(status().isOk())
                .andExpect(jsonPath("$.passed").value(5));
        assertThat(sandbox.codes).hasSize(1);
        sandbox.available = false;
        run("x = 1").andExpect(status().isServiceUnavailable());
    }
}
