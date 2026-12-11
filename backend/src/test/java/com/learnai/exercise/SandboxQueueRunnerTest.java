package com.learnai.exercise;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * File de fichiers vers le bac à sable (story #61), avec un faux bac à sable Java qui suit le protocole de
 * {@code sandbox/sandbox_server.py} (réservation par renommage, résultat écrit à côté puis renommé, battement).
 */
class SandboxQueueRunnerTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final List<CodeExercise.Test> TESTS = List.of(new CodeExercise.Test("first", "assert f() == 1"),
            new CodeExercise.Test("second", "assert f() == 2"));

    @TempDir
    Path root;

    @BeforeEach
    void folders() throws Exception {
        Files.createDirectories(root.resolve("jobs"));
        Files.createDirectories(root.resolve("results"));
    }

    private SandboxQueueRunner runner(Duration margin) {
        return new SandboxQueueRunner(root, JSON, Clock.systemUTC(), Duration.ofSeconds(15), margin);
    }

    private void beat(long at) throws Exception {
        Files.writeString(root.resolve("heartbeat"), "{\"at\": " + at + "}");
    }

    /** Faux bac à sable : réserve le 1er travail, répond `answer` (complété de l'id). */
    private Thread fakeSandbox(ObjectNode answer, AtomicReference<JsonNode> seen) {
        Thread thread = new Thread(() -> {
            try {
                for (int i = 0; i < 200; i++) {
                    try (var files = Files.list(root.resolve("jobs"))) {
                        Path job = files.filter(p -> p.toString().endsWith(".json")).findFirst().orElse(null);
                        if (job != null) {
                            String id = job.getFileName().toString().replace(".json", "");
                            Path running = root.resolve("jobs/" + id + ".running");
                            Files.move(job, running, StandardCopyOption.ATOMIC_MOVE);
                            seen.set(JSON.readTree(running.toFile()));
                            Files.delete(running);
                            answer.put("id", id);
                            Path tmp = root.resolve("results/" + id + ".json.tmp");
                            Files.writeString(tmp, JSON.writeValueAsString(answer));
                            Files.move(tmp, root.resolve("results/" + id + ".json"), StandardCopyOption.ATOMIC_MOVE);
                            return;
                        }
                    }
                    Thread.sleep(20);
                }
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        thread.start();
        return thread;
    }

    @Test
    void aRunIsQueuedAnsweredAndCleanedUp() throws Exception {
        beat(System.currentTimeMillis());
        ObjectNode answer = (ObjectNode) JSON.readTree("{\"status\": \"ok\", \"passed\": 1, \"total\": 2, \"tests\": ["
                + "{\"name\": \"first\", \"passed\": true, \"message\": \"\"},"
                + "{\"name\": \"second\", \"passed\": false, \"message\": \"f() should return 2\"}],"
                + " \"error\": null, \"output\": \"hi\\n\", \"outputTruncated\": false, \"durationMs\": 120}");
        AtomicReference<JsonNode> seen = new AtomicReference<>();
        Thread sandbox = fakeSandbox(answer, seen);
        CodeRunner.RunReport report = runner(Duration.ofSeconds(5)).run("def f():\n    return 1\n", TESTS,
                Duration.ofSeconds(10));
        sandbox.join();
        assertThat(report.status()).isEqualTo(CodeRunner.Status.OK);
        assertThat(report.passed()).isEqualTo(1);
        assertThat(report.total()).isEqualTo(2);
        assertThat(report.tests()).extracting(CodeRunner.TestOutcome::message).containsExactly("", "f() should return 2");
        assertThat(report.output()).isEqualTo("hi\n");
        assertThat(report.durationMs()).isEqualTo(120);
        // demande transmise : code, tests (avec leur code), délai, date de dépôt
        assertThat(seen.get().path("code").asText()).startsWith("def f()");
        assertThat(seen.get().path("tests").get(1).path("code").asText()).isEqualTo("assert f() == 2");
        assertThat(seen.get().path("timeoutSeconds").asInt()).isEqualTo(10);
        assertThat(seen.get().path("submittedAt").asLong()).isPositive();
        try (var left = Files.list(root.resolve("results"))) {
            assertThat(left).isEmpty();
        }
    }

    @Test
    void aTimeoutIsReportedAsSuch() throws Exception {
        beat(System.currentTimeMillis());
        ObjectNode answer = (ObjectNode) JSON.readTree("{\"status\": \"timeout\", \"tests\": ["
                + "{\"passed\": true}, {\"passed\": false, \"message\": \"Time limit exceeded (10 s): the program was stopped.\"}],"
                + " \"error\": \"Time limit exceeded (10 s): the program was stopped.\"}");
        Thread sandbox = fakeSandbox(answer, new AtomicReference<>());
        CodeRunner.RunReport report = runner(Duration.ofSeconds(5)).run("x", TESTS, Duration.ofSeconds(10));
        sandbox.join();
        assertThat(report.status()).isEqualTo(CodeRunner.Status.TIMEOUT);
        assertThat(report.passed()).isEqualTo(1);
        assertThat(report.tests().get(0).name()).isEqualTo("first");
        assertThat(report.error()).contains("Time limit exceeded");
    }

    @Test
    void aStoppedSandboxIsUnavailableAtOnce() throws Exception {
        assertThat(runner(Duration.ofSeconds(5)).available()).isFalse();
        beat(System.currentTimeMillis() - 60_000);
        assertThat(runner(Duration.ofSeconds(5)).available()).isFalse();
        assertThatThrownBy(() -> runner(Duration.ofSeconds(5)).run("x", TESTS, Duration.ofSeconds(10)))
                .isInstanceOf(CodeSandboxUnavailableException.class);
        try (var jobs = Files.list(root.resolve("jobs"))) {
            assertThat(jobs).isEmpty();
        }
    }

    @Test
    void noAnswerWithinTheDelayRemovesTheJobAndFails() throws Exception {
        beat(System.currentTimeMillis());
        long started = System.nanoTime();
        assertThatThrownBy(() -> runner(Duration.ZERO).run("x", TESTS, Duration.ofSeconds(1)))
                .isInstanceOf(CodeSandboxUnavailableException.class);
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(3));
        try (var jobs = Files.list(root.resolve("jobs"))) {
            assertThat(jobs).isEmpty();
        }
    }
}
