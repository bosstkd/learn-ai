package com.learnai.exercise;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Story #254 : « Run » et « Validate » par le bac à sable quand runner-service n'a pas de moteur Docker (DevPilot), et
 * repli {@link FallbackPythonRunClient}. Le vrai bac à sable est testé par {@code sandbox/tests/test_story_254.py}.
 */
class SandboxPythonRunClientTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void aFreeRunIsReadInTheRunnerContract() throws Exception {
        JsonNode node = mapper.readTree("{\"status\":\"ok\",\"durationMs\":17,\"run\":{\"status\":\"RUNTIME_ERROR\","
                + "\"exitCode\":1,\"stdout\":\"1\\n\",\"stderr\":\"Traceback (most recent call last):\\n  File "
                + "\\\"<learner>\\\", line 3, in <module>\\nZeroDivisionError: division by zero\\n\","
                + "\"stdoutTruncated\":false,\"stderrTruncated\":false}}");
        PythonRunOutcome outcome = SandboxPythonRunClient.runOutcome(node);
        assertThat(outcome).isEqualTo(new PythonRunOutcome("RUNTIME_ERROR", 1, "1\n", outcome.stderr(), false, false,
                17));
        PythonRunResult result = PythonRunService.resultOf("ex", outcome, 10);
        assertThat(result.error()).isEqualTo(new PythonError("ZeroDivisionError", 3, "division by zero"));
        assertThat(SandboxPythonRunClient.runOutcome(mapper.readTree("{\"status\":\"error\"}")).status())
                .isEqualTo(PythonRunOutcome.RUNNER_UNAVAILABLE);
    }

    @Test
    void theSandboxStatusesBecomeALineSignedByTheBackendToken() throws Exception {
        String token = "cd".repeat(32);
        JsonNode node = mapper.readTree("{\"status\":\"ok\",\"loadStatus\":\"PASSED\",\"tests\":["
                + "{\"status\":\"PASSED\",\"passed\":true},{\"status\":\"ASSERTION\",\"passed\":false}]}");
        Optional<ValidationReport> report = ValidationReport.parse(SandboxPythonRunClient.signedLine(node, token, 2),
                token, 2);
        assertThat(report).contains(new ValidationReport("PASSED", List.of("PASSED", "ASSERTION")));
        JsonNode timedOut = mapper.readTree("{\"status\":\"timeout\",\"tests\":[{\"passed\":false}]}");
        assertThat(ValidationReport.parse(SandboxPythonRunClient.signedLine(timedOut, token, 1), token, 1))
                .contains(new ValidationReport("PASSED", List.of("TIMEOUT")));
    }

    @Test
    void aStoppedSandboxIsUnavailableWithoutException(@TempDir Path dir) throws Exception {
        SandboxPythonRunClient stopped = new SandboxPythonRunClient(
                new SandboxQueueRunner(dir, mapper, Clock.systemUTC(), Duration.ofSeconds(15)), Duration.ofSeconds(1));
        assertThat(stopped.available()).isFalse();
        assertThat(stopped.run("print(1)").status()).isEqualTo(PythonRunOutcome.RUNNER_UNAVAILABLE);
        assertThat(stopped.validate("x", List.of("def test_a(): pass"), "ab".repeat(16), 100).status())
                .isEqualTo(PythonRunOutcome.RUNNER_UNAVAILABLE);
        assertThat(SandboxQueueRunner.disabled(mapper, Clock.systemUTC()).available()).isFalse();
    }

    @Test
    void aRunIsQueuedAsAFreeRunJob(@TempDir Path dir) throws Exception {
        Files.createDirectories(dir.resolve("jobs"));
        Files.createDirectories(dir.resolve("results"));
        Files.writeString(dir.resolve("heartbeat"), "{\"at\":" + System.currentTimeMillis() + "}");
        SandboxQueueRunner queue = new SandboxQueueRunner(dir, mapper, Clock.systemUTC(), Duration.ofSeconds(15),
                Duration.ofSeconds(2));
        Thread fakeSandbox = new Thread(() -> {
            try {
                for (int i = 0; i < 100; i++) {
                    try (var files = Files.list(dir.resolve("jobs"))) {
                        Optional<Path> job = files.filter(p -> p.toString().endsWith(".json")).findFirst();
                        if (job.isPresent()) {
                            JsonNode request = mapper.readTree(job.get().toFile());
                            String id = request.path("id").asText();
                            String answer = "run".equals(request.path("kind").asText())
                                    && request.path("tests").isEmpty()
                                    ? "{\"status\":\"ok\",\"run\":{\"status\":\"OK\",\"exitCode\":0,\"stdout\":\"ok\\n\","
                                    + "\"stderr\":\"\"}}" : "{\"status\":\"invalid\"}";
                            Files.writeString(dir.resolve("results").resolve(id + ".json"), answer);
                            return;
                        }
                    }
                    Thread.sleep(20);
                }
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        fakeSandbox.start();
        PythonRunOutcome outcome = new SandboxPythonRunClient(queue, Duration.ofSeconds(1)).run("print('ok')");
        fakeSandbox.join();
        assertThat(outcome.status()).isEqualTo("OK");
        assertThat(outcome.stdout()).isEqualTo("ok\n");
    }

    @Test
    void theFallbackUsesTheRunnerServiceWhenItCanRunThenTheSandbox() {
        boolean[] runnerUp = {true};
        boolean[] sandboxUp = {true};
        FallbackPythonRunClient client = new FallbackPythonRunClient(fake(() -> runnerUp[0], "runner"),
                fake(() -> sandboxUp[0], "sandbox"));
        assertThat(client.run("x").stdout()).isEqualTo("runner");
        assertThat(client.validate("x", List.of("t"), "t", 1, true).stdout()).isEqualTo("runner-details");
        runnerUp[0] = false;
        assertThat(client.run("x").stdout()).isEqualTo("sandbox");
        assertThat(client.validate("x", List.of("t"), "t", 1).stdout()).isEqualTo("sandbox");
        sandboxUp[0] = false;
        assertThat(client.available()).isFalse();
        assertThat(client.run("x").status()).isEqualTo(PythonRunOutcome.RUNNER_UNAVAILABLE);
    }

    private static PythonRunClient fake(java.util.function.BooleanSupplier up, String name) {
        return new PythonRunClient() {
            @Override
            public PythonRunOutcome run(String code) {
                return new PythonRunOutcome("OK", 0, name, "", false, false, 1);
            }

            @Override
            public PythonRunOutcome validate(String code, List<String> tests, String token, int ms) {
                return run(code);
            }

            @Override
            public PythonRunOutcome validate(String code, List<String> tests, String token, int ms, boolean details) {
                return new PythonRunOutcome("OK", 0, name + (details ? "-details" : ""), "", false, false, 1);
            }

            @Override
            public boolean available() {
                return up.getAsBoolean();
            }
        };
    }
}
