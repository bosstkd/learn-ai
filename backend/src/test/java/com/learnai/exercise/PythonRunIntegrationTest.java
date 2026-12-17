package com.learnai.exercise;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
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
import com.learnai.progress.CourseProgressRepository;
import com.learnai.support.Accounts;
import com.learnai.support.MutableClock;
import com.learnai.support.RecordingMailer;
import com.learnai.support.Sessions;
import com.learnai.support.SharedContextIntegrationTest;
import com.learnai.user.UserRepository;
import java.nio.charset.StandardCharsets;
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
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Story #250 : bouton « Run » d'un exercice ({@code POST /api/exercises/{id}/run}). Accès comme l'exercice de
 * l'examen, code vide / > 20 Ko refusé SANS appel au service, sorties standard et d'erreur séparées, erreur Python
 * (type, ligne, message), codes traduits TIMEOUT/MEMORY_LIMIT/OUTPUT_TRUNCATED, 503 BUSY/UNAVAILABLE, 429 au-delà de
 * 10 exécutions par minute, Unicode intact. Faux service d'exécution ({@link PythonRunService#useClient}) ; le vrai
 * client HTTP est testé par {@link HttpPythonRunClientTest}.
 */
class PythonRunIntegrationTest extends SharedContextIntegrationTest {

    private static final String COURSE = "python-data-structures";
    private static final String EXERCISE = "word-frequencies";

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
    private PythonRunService service;

    @Autowired
    private MongoTemplate mongo;

    private PythonRunClient original;
    private FakeRunner runner;
    private String userId;
    private String token;

    /** Faux service d'exécution : renvoie `next` et note les codes reçus. */
    static class FakeRunner implements PythonRunClient {
        volatile PythonRunOutcome next = new PythonRunOutcome("OK", 0, "hello\n", "", false, false, 12);
        volatile CountDownLatch hold;
        final List<String> codes = new ArrayList<>();

        @Override
        public PythonRunOutcome run(String code) {
            synchronized (this) {
                codes.add(code);
            }
            if (hold != null) {
                try {
                    hold.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            return next;
        }
    }

    @BeforeEach
    void setUp() throws Exception {
        users.deleteAll();
        progress.deleteAll();
        readings.deleteAll();
        mongo.dropCollection(CodeRunAttempt.class);
        runner = new FakeRunner();
        original = service.useClient(runner);
        MvcResult registered = Accounts.register(mvc, mailer, "ada-run@example.com", "secret123456");
        userId = json.readTree(registered.getResponse().getContentAsString()).at("/user/id").asText();
        token = Sessions.token(registered);
    }

    @AfterEach
    void restore() {
        service.useClient(original);
        mongo.dropCollection(CodeRunAttempt.class);
    }

    private void readEverySection(String courseId) {
        List<Integer> orders = contents.findById(courseId).orElseThrow().getSections().stream()
                .map(CourseSection::order).toList();
        readings.save(new CourseReading(CourseReading.key(userId, courseId), userId, courseId, orders, Instant.now()));
    }

    private ResultActions run(String exerciseId, String code) throws Exception {
        return mvc.perform(post("/api/exercises/" + exerciseId + "/run").cookie(Sessions.cookie(token))
                .contentType(MediaType.APPLICATION_JSON).characterEncoding(StandardCharsets.UTF_8)
                .content(json.writeValueAsString(Map.of("code", code))));
    }

    private ResultActions run(String code) throws Exception {
        return run(EXERCISE, code);
    }

    @Test
    void theRunIsProtectedLikeTheExercise() throws Exception {
        mvc.perform(post("/api/exercises/" + EXERCISE + "/run").contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"print(1)\"}")).andExpect(status().isUnauthorized());
        run("print(1)").andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("COURSE_NOT_READ"));
        run("unknown-exercise", "print(1)").andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CODE_EXERCISE_NOT_FOUND"));
        assertThat(runner.codes).isEmpty();
    }

    @Test
    void aSuccessfulRunSendsTheCodeAndShowsStdoutAndStderrSeparatelyWithUnicodeIntact() throws Exception {
        readEverySection(COURSE);
        String code = "print('héllo 🎉')\nimport sys\nprint('warn ✓', file=sys.stderr)\n";
        runner.next = new PythonRunOutcome("OK", 0, "héllo 🎉\n", "warn ✓\n", false, false, 35);
        MvcResult result = run(code).andExpect(status().isOk()).andReturn();
        JsonNode body = json.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
        assertThat(runner.codes).containsExactly(code);
        assertThat(body.path("status").asText()).isEqualTo("OK");
        assertThat(body.path("code").isNull()).isTrue();
        assertThat(body.path("stdout").asText()).isEqualTo("héllo 🎉\n");
        assertThat(body.path("stderr").asText()).isEqualTo("warn ✓\n");
        assertThat(body.path("exerciseId").asText()).isEqualTo(EXERCISE);
        assertThat(body.path("timeoutSeconds").asInt()).isEqualTo(10);
        assertThat(body.path("error").isNull()).isTrue();
    }

    @Test
    void syntaxAndRuntimeErrorsGiveThePythonTypeLineAndMessage() throws Exception {
        readEverySection(COURSE);
        runner.next = new PythonRunOutcome("SYNTAX_ERROR", 3, "",
                "  File \"<learner>\", line 2\n    print(\n         ^\nSyntaxError: '(' was never closed\n",
                false, false, 20);
        run("x = 1\nprint(\n").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SYNTAX_ERROR"))
                .andExpect(jsonPath("$.code").value("CODE_RUN_SYNTAX_ERROR"))
                .andExpect(jsonPath("$.error.type").value("SyntaxError"))
                .andExpect(jsonPath("$.error.line").value(2))
                .andExpect(jsonPath("$.error.message").value("'(' was never closed"));
        runner.next = new PythonRunOutcome("RUNTIME_ERROR", 1, "before\n",
                "Traceback (most recent call last):\n  File \"<learner>\", line 3, in <module>\n"
                        + "ZeroDivisionError: division by zero\n", false, false, 20);
        run("print('before')\n\n1 / 0\n").andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("CODE_RUN_RUNTIME_ERROR"))
                .andExpect(jsonPath("$.stdout").value("before\n"))
                .andExpect(jsonPath("$.error.type").value("ZeroDivisionError"))
                .andExpect(jsonPath("$.error.line").value(3));
    }

    @Test
    void timeoutMemoryAndTruncatedOutputsAreGivenATranslatedCode() throws Exception {
        readEverySection(COURSE);
        runner.next = new PythonRunOutcome("TIMEOUT", null, "", "", false, false, 10_000);
        run("while True: pass\n").andExpect(status().isOk()).andExpect(jsonPath("$.code").value("CODE_RUN_TIMEOUT"))
                .andExpect(jsonPath("$.params.seconds").value(10));
        runner.next = new PythonRunOutcome("MEMORY_LIMIT", 137, "", "", false, false, 300);
        run("x = 'a' * 10**10\n").andExpect(jsonPath("$.code").value("CODE_RUN_MEMORY_LIMIT"));
        runner.next = new PythonRunOutcome("OUTPUT_TRUNCATED", 0, "x".repeat(70_000), "", true, false, 300);
        run("print('x' * 10_000_000)\n").andExpect(jsonPath("$.code").value("CODE_RUN_OUTPUT_TRUNCATED"))
                .andExpect(jsonPath("$.stdoutTruncated").value(true))
                .andExpect(jsonPath("$.stdout.length()").doesNotExist());
        PythonRunResult cut = PythonRunService.resultOf(EXERCISE, runner.next, 10);
        assertThat(cut.stdout()).hasSize(PythonRunService.MAX_OUTPUT_CHARS);
    }

    @Test
    void aBusyOrStoppedRunnerAnswers503WithACode() throws Exception {
        readEverySection(COURSE);
        runner.next = PythonRunOutcome.busy();
        run("print(1)").andExpect(status().isServiceUnavailable()).andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.code").value("CODE_RUNNER_BUSY"));
        runner.next = PythonRunOutcome.unavailable();
        run("print(1)").andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("CODE_RUNNER_UNAVAILABLE"));
        // client par défaut sans URL : indisponible, jamais d'exception
        assertThat(PythonRunClient.UNAVAILABLE.run("print(1)").status()).isEqualTo("RUNNER_UNAVAILABLE");
    }

    @Test
    void anEmptyOrTooLargeCodeIsRefusedWithoutCallingTheRunner() throws Exception {
        readEverySection(COURSE);
        run("   \n").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("CODE_EXERCISE_INVALID"))
                .andExpect(jsonPath("$.fieldCodes.code").value("CODE_EXERCISE_CODE_REQUIRED"));
        // 20 000 octets acceptés, 20 001 refusés (un « é » = 2 octets : compté en octets UTF-8)
        String limit = "#" + "a".repeat(PythonRunService.MAX_CODE_BYTES - 1);
        run(limit).andExpect(status().isOk());
        run("é" + "a".repeat(PythonRunService.MAX_CODE_BYTES - 1)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldCodes.code").value("CODE_RUN_CODE_TOO_LARGE"))
                .andExpect(jsonPath("$.fieldParams.code.max").value(20));
        assertThat(runner.codes).hasSize(1);
    }

    @Test
    void moreThanTenRunsPerMinuteAreRefusedWith429AndTheWaitingTime() throws Exception {
        readEverySection(COURSE);
        for (int i = 0; i < 10; i++) {
            run("print(" + i + ")").andExpect(status().isOk());
        }
        MvcResult refused = run("print(10)").andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("CODE_RUN_RATE_LIMITED"))
                .andExpect(header().exists("Retry-After")).andReturn();
        long seconds = Long.parseLong(refused.getResponse().getHeader("Retry-After"));
        assertThat(seconds).isBetween(1L, 60L);
        assertThat(json.readTree(refused.getResponse().getContentAsString()).at("/params/seconds").asLong())
                .isEqualTo(seconds);
        assertThat(runner.codes).hasSize(10);
    }

    @Test
    void theLimitIsAFixedWindowPerLearnerThatStartsAgainOnceOver() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-16T10:00:00Z"));
        CodeRunRateLimiter limiter = new CodeRunRateLimiter(mongo, clock, 3, Duration.ofMinutes(1));
        for (int i = 0; i < 3; i++) {
            limiter.acquire("learner-a");
        }
        clock.advance(Duration.ofSeconds(20));
        assertThatThrownBy(() -> limiter.acquire("learner-a")).isInstanceOfSatisfying(
                CodeRunRateLimitedException.class,
                e -> assertThat(e.getRetryAfter()).isEqualTo(Duration.ofSeconds(40)));
        limiter.acquire("learner-b"); // un autre apprenant n'est pas concerné
        clock.advance(Duration.ofSeconds(40));
        limiter.acquire("learner-a"); // nouvelle fenêtre
    }

    @Test
    void aDoubleClickRunsTheCodeOnlyOnce() throws Exception {
        readEverySection(COURSE);
        runner.hold = new CountDownLatch(1);
        Thread first = new Thread(() -> {
            try {
                run("print('first')").andExpect(status().isOk());
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        first.start();
        for (int i = 0; i < 100 && runner.codes.isEmpty(); i++) {
            Thread.sleep(20);
        }
        run("print('second')").andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("CODE_EXERCISE_RUN_IN_PROGRESS"));
        runner.hold.countDown();
        first.join(5000);
        assertThat(runner.codes).containsExactly("print('first')");
    }

    @Test
    void storyTwoSixtyThreeARunRefusedByABusyOrStoppedRunnerIsNotCountedInTheLimit() throws Exception {
        readEverySection(COURSE);
        for (int i = 0; i < 9; i++) {
            run("print(" + i + ")").andExpect(status().isOk());
        }
        // 30 refus (occupé puis arrêté) : rien n'est exécuté, rien n'est décompté
        for (int i = 0; i < 15; i++) {
            runner.next = PythonRunOutcome.busy();
            run("print('busy')").andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.code").value("CODE_RUNNER_BUSY"));
            runner.next = PythonRunOutcome.unavailable();
            run("print('down')").andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.code").value("CODE_RUNNER_UNAVAILABLE"));
        }
        assertThat(service.limiterCount(userId)).isEqualTo(9);
        runner.next = new PythonRunOutcome("OK", 0, "ok\n", "", false, false, 3);
        run("print('tenth')").andExpect(status().isOk());
        run("print('eleventh')").andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("CODE_RUN_RATE_LIMITED"));
    }

    @Test
    void storyTwoSixtyThreeAReleaseNeverTouchesALaterWindowNorGoesBelowZero() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-17T10:00:00Z"));
        CodeRunRateLimiter limiter = new CodeRunRateLimiter(mongo, clock, 2, Duration.ofMinutes(1));
        Instant first = limiter.acquire("learner-c");
        limiter.release("learner-c", first);
        limiter.release("learner-c", first); // déjà rendu : jamais négatif
        assertThat(limiter.countOf("learner-c")).isZero();
        limiter.acquire("learner-c");
        clock.advance(Duration.ofMinutes(2));
        Instant second = limiter.acquire("learner-c");
        limiter.release("learner-c", first); // fenêtre précédente : sans effet sur la nouvelle
        assertThat(limiter.countOf("learner-c")).isEqualTo(1);
        limiter.release("learner-c", second);
        assertThat(limiter.countOf("learner-c")).isZero();
        limiter.release("learner-c", null); // inconnu : rien
    }
}
