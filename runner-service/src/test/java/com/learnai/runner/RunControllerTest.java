package com.learnai.runner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {"runner.docker-url=http://127.0.0.1:9", "runner.queue-wait=PT0.2S",
        "runner.cleanup-interval=PT1H", "runner.api-token=" + RunControllerTest.TOKEN})
@AutoConfigureMockMvc
class RunControllerTest {
    static final String TOKEN = "0123456789abcdef0123456789abcdef-test";
    @TestConfiguration
    static class FakeEngine {
        @Bean
        @Primary
        FakeDockerEngine fakeDockerEngine() {
            return new FakeDockerEngine();
        }
    }

    @Autowired
    MockMvc mvc;
    @Autowired
    FakeDockerEngine engine;

    @BeforeEach
    void reset() {
        engine.behaviour = code -> code.contains("1/0") ? FakeDockerEngine.Outcome.exit(1, "", "ZeroDivisionError")
                : FakeDockerEngine.Outcome.exit(0, "ok\n", "");
        engine.failOn = null;
        engine.available = true;
        engine.gate = null;
    }

    @Test
    void printOkRunsAndAnswersOk() throws Exception {
        mvc.perform(post("/api/runs").header(RunnerAuthentication.HEADER, TOKEN).contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"print('ok')\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("OK"))
                .andExpect(jsonPath("$.exitCode").value(0))
                .andExpect(jsonPath("$.stdout").value("ok\n"))
                .andExpect(jsonPath("$.stdoutTruncated").value(false));
        mvc.perform(post("/api/runs").header(RunnerAuthentication.HEADER, TOKEN).contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"1/0\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("RUNTIME_ERROR"));
        assertThat(engine.containers).isEmpty();
    }

    @Test
    void anInvalidProgramIsRefusedWithoutStartingAnything() throws Exception {
        int before = engine.calls.size();
        mvc.perform(post("/api/runs").header(RunnerAuthentication.HEADER, TOKEN).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.status").value("INVALID_CODE"));
        mvc.perform(post("/api/runs").header(RunnerAuthentication.HEADER, TOKEN).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + "x".repeat(20_001) + "\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/runs").header(RunnerAuthentication.HEADER, TOKEN).contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"a\\u0000\"}"))
                .andExpect(status().isBadRequest());
        assertThat(engine.calls).hasSize(before);
    }

    @Test
    void storyTwoFiftyOneAValidationGivesTheTokenOnStdinAndTheTestsInThePayload() throws Exception {
        String token = "ab".repeat(32);
        engine.behaviour = payload -> FakeDockerEngine.Outcome.exit(0, "@@learnai-validation@@ " + token + " {}\n", "");
        mvc.perform(post("/api/validations").header(RunnerAuthentication.HEADER, TOKEN).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"def f(): pass\",\"tests\":[\"def test_a():\\n    assert f() is None\"],"
                                + "\"token\":\"" + token + "\",\"testTimeoutMs\":1500}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("OK"))
                .andExpect(jsonPath("$.stdout").value("@@learnai-validation@@ " + token + " {}\n"));
        assertThat(engine.stdin.values()).hasSize(1);
        assertThat(new String(engine.stdin.values().iterator().next())).isEqualTo(token + "\n");
        java.util.Map<String, Object> body = engine.bodies.values().stream()
                .filter(b -> b.containsKey("Entrypoint")).findFirst().orElseThrow();
        String payload = ((java.util.List<?>) body.get("Cmd")).get(0).toString();
        assertThat(payload).contains("\"tests\":[\"def test_a()").contains("\"testTimeoutMs\":1500")
                .contains("\"deadlineMs\":9300").contains("\"preloadMs\":5000").doesNotContain(token);
        assertThat(engine.calls).containsSubsequence("create", "attach", "start", "wait", "logs", "delete");
        assertThat(engine.containers).isEmpty();
    }

    @Test
    void storyTwoFiftyOneAnInvalidValidationIsRefusedWithoutStartingAnything() throws Exception {
        int before = engine.calls.size();
        String token = "ab".repeat(32);
        for (String content : new String[] {
                "{\"code\":\"x\",\"tests\":[],\"token\":\"" + token + "\"}",
                "{\"code\":\"x\",\"tests\":[\"t\"],\"token\":\"short\"}",
                "{\"code\":\"x\",\"tests\":[\"t\"],\"token\":\"" + token.toUpperCase() + "\"}",
                "{\"tests\":[\"t\"],\"token\":\"" + token + "\"}"}) {
            mvc.perform(post("/api/validations").header(RunnerAuthentication.HEADER, TOKEN).contentType(MediaType.APPLICATION_JSON).content(content))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.status").value("INVALID_CODE"));
        }
        assertThat(engine.calls).hasSize(before);
    }

    @Test
    void anUnreachableEngineAnswers503RunnerUnavailable() throws Exception {
        engine.failOn = "create";
        mvc.perform(post("/api/runs").header(RunnerAuthentication.HEADER, TOKEN).contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"print(1)\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value("RUNNER_UNAVAILABLE"));
    }

    @Test
    void healthIsGreenAndReportsTheEngine() throws Exception {
        mvc.perform(get("/api/health")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.docker").value("UP"))
                .andExpect(jsonPath("$.image").value("learnai-python-runner:1.8.0"))
                .andExpect(jsonPath("$.maxConcurrent").value(4));
        engine.available = false;
        mvc.perform(get("/api/health")).andExpect(status().isOk()).andExpect(jsonPath("$.docker").value("UNAVAILABLE"));
    }

    @Test
    void aFifthSimultaneousRunGets503RunnerBusy() throws Exception {
        engine.gate = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(4);
        try {
            for (int i = 0; i < 4; i++) {
                pool.submit(() -> mvc.perform(post("/api/runs").header(RunnerAuthentication.HEADER, TOKEN).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"print(1)\"}")));
            }
            while (engine.concurrent.get() < 4) {
                Thread.sleep(5);
            }
            mvc.perform(post("/api/runs").header(RunnerAuthentication.HEADER, TOKEN).contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"print(1)\"}"))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(header().string("Retry-After", "1"))
                    .andExpect(jsonPath("$.status").value("RUNNER_BUSY"));
        } finally {
            engine.gate.countDown();
            pool.shutdown();
            pool.awaitTermination(10, java.util.concurrent.TimeUnit.SECONDS);
        }
        assertThat(engine.containers).isEmpty();
    }

    @Test
    void storyTwoFiftyFourARunWithoutTheRightTokenIsRefusedWithoutStartingAnything() throws Exception {
        int before = engine.calls.size();
        mvc.perform(post("/api/runs").contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"print(1)\"}"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.status").value("UNAUTHORIZED"));
        mvc.perform(post("/api/runs").header(RunnerAuthentication.HEADER, TOKEN + "x")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"print(1)\"}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/validations").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
        assertThat(engine.calls).hasSize(before);
        mvc.perform(get("/api/health")).andExpect(status().isOk())
                .andExpect(jsonPath("$.authentication").value("REQUIRED"));
    }

    @Test
    void storyTwoFiftyFourDetailsAreAskedOnlyWhenRequested() throws Exception {
        String token = "cd".repeat(32);
        engine.behaviour = payload -> FakeDockerEngine.Outcome.exit(0, "", "");
        mvc.perform(post("/api/validations").header(RunnerAuthentication.HEADER, TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"x = 1\",\"tests\":[\"def test_a():\\n    assert x\"],"
                                + "\"token\":\"" + token + "\",\"details\":true}"))
                .andExpect(status().isOk());
        String payload = engine.bodies.values().stream().filter(b -> b.containsKey("Entrypoint"))
                .map(b -> ((java.util.List<?>) b.get("Cmd")).get(0).toString())
                .filter(p -> p.contains("x = 1")).findFirst().orElseThrow();
        assertThat(payload).contains("\"details\":true");
    }

    @Test
    void storyThreeHundredFiftyOneTheLoadTimeOfEachValidationIsMeasuredAgainstItsBudget() throws Exception {
        String token = "ef".repeat(32);
        engine.behaviour = payload -> FakeDockerEngine.Outcome.exit(0, "@@learnai-validation@@ " + token
                + " {\"load\":\"PASSED\",\"tests\":[\"PASSED\"],\"libraryLoadMs\":6200}\n", "");
        mvc.perform(post("/api/validations").header(RunnerAuthentication.HEADER, TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"import pandas\",\"tests\":[\"def test_a():\\n    assert 1\"],"
                                + "\"token\":\"" + token + "\"}"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/health")).andExpect(status().isOk())
                .andExpect(jsonPath("$.preload.budgetMs").value(5000))
                .andExpect(jsonPath("$.preload.lastMs").value(6200))
                .andExpect(jsonPath("$.preload.withinBudget").value(false));
    }
}
