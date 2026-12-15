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
        "runner.cleanup-interval=PT1H"})
@AutoConfigureMockMvc
class RunControllerTest {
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
        mvc.perform(post("/api/runs").contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"print('ok')\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("OK"))
                .andExpect(jsonPath("$.exitCode").value(0))
                .andExpect(jsonPath("$.stdout").value("ok\n"))
                .andExpect(jsonPath("$.stdoutTruncated").value(false));
        mvc.perform(post("/api/runs").contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"1/0\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("RUNTIME_ERROR"));
        assertThat(engine.containers).isEmpty();
    }

    @Test
    void anInvalidProgramIsRefusedWithoutStartingAnything() throws Exception {
        int before = engine.calls.size();
        mvc.perform(post("/api/runs").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.status").value("INVALID_CODE"));
        mvc.perform(post("/api/runs").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + "x".repeat(20_001) + "\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/runs").contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"a\\u0000\"}"))
                .andExpect(status().isBadRequest());
        assertThat(engine.calls).hasSize(before);
    }

    @Test
    void anUnreachableEngineAnswers503RunnerUnavailable() throws Exception {
        engine.failOn = "create";
        mvc.perform(post("/api/runs").contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"print(1)\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value("RUNNER_UNAVAILABLE"));
    }

    @Test
    void healthIsGreenAndReportsTheEngine() throws Exception {
        mvc.perform(get("/api/health")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.docker").value("UP"))
                .andExpect(jsonPath("$.image").value("learnai-python-runner:1.0.0"))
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
                pool.submit(() -> mvc.perform(post("/api/runs").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"print(1)\"}")));
            }
            while (engine.concurrent.get() < 4) {
                Thread.sleep(5);
            }
            mvc.perform(post("/api/runs").contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"print(1)\"}"))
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
}
