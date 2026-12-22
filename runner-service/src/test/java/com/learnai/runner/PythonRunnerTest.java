package com.learnai.runner;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Story #248 : conteneur neuf par exécution, suppression garantie, orphelins, sémaphore de 4, codes stables. */
class PythonRunnerTest {
    private static RunnerProperties props(Duration queueWait) {
        return new RunnerProperties("http://proxy:2375", null, null, null, 0, 0, 0, null, null, 0, 0, queueWait, 0,
                null, null, null);
    }

    private final FakeDockerEngine engine = new FakeDockerEngine();

    @Test
    void fiftyRunsIncludingFailuresLeaveNoContainerBehind() {
        PythonRunner runner = new PythonRunner(props(null), engine, new ContainerJournal(""));
        engine.behaviour = code -> switch (code) {
            case "syntax" -> FakeDockerEngine.Outcome.exit(3, "", "SyntaxError");
            case "boom" -> FakeDockerEngine.Outcome.exit(1, "", "ZeroDivisionError");
            case "loop" -> FakeDockerEngine.Outcome.hanging();
            case "oom" -> FakeDockerEngine.Outcome.exit(137, "", "");
            default -> FakeDockerEngine.Outcome.exit(0, "ok\n", "");
        };
        List<String> programs = List.of("print('ok')", "syntax", "boom", "loop", "oom");
        List<String> names = new ArrayList<>();
        for (int i = 0; i < 50; i++) {
            RunResult result = runner.run(programs.get(i % programs.size()));
            assertThat(result.status()).isNotEqualTo(RunStatus.RUNNER_UNAVAILABLE);
        }
        names.addAll(engine.bodies.keySet());
        assertThat(names).hasSize(50).doesNotHaveDuplicates().allMatch(n -> n.startsWith("learnai-run-"));
        assertThat(engine.containers).isEmpty();
        assertThat(engine.calls.stream().filter("create"::equals).count()).isEqualTo(50);
        assertThat(engine.calls.stream().filter("delete"::equals).count()).isEqualTo(50);
    }

    @Test
    void eachExitIsMappedToAStableCode() {
        PythonRunner runner = new PythonRunner(props(null), engine, new ContainerJournal(""));
        engine.behaviour = code -> switch (code) {
            case "syntax" -> FakeDockerEngine.Outcome.exit(3, "", "SyntaxError: invalid syntax");
            case "boom" -> FakeDockerEngine.Outcome.exit(1, "before\n", "ZeroDivisionError");
            case "loop" -> FakeDockerEngine.Outcome.hanging();
            case "oom" -> FakeDockerEngine.Outcome.exit(137, "", "");
            case "memoryerror" -> FakeDockerEngine.Outcome.exit(4, "", "MemoryError");
            case "flood" -> FakeDockerEngine.Outcome.exit(0, "x".repeat(70_000), "");
            default -> FakeDockerEngine.Outcome.exit(0, "ok\n", "");
        };
        RunResult ok = runner.run("print('ok')");
        assertThat(ok.status()).isEqualTo(RunStatus.OK);
        assertThat(ok.exitCode()).isZero();
        assertThat(ok.stdout()).isEqualTo("ok\n");
        assertThat(runner.run("syntax").status()).isEqualTo(RunStatus.SYNTAX_ERROR);
        RunResult boom = runner.run("boom");
        assertThat(boom.status()).isEqualTo(RunStatus.RUNTIME_ERROR);
        assertThat(boom.stdout()).isEqualTo("before\n");
        RunResult loop = runner.run("loop");
        assertThat(loop.status()).isEqualTo(RunStatus.TIMEOUT);
        assertThat(loop.exitCode()).isNull();
        assertThat(runner.run("oom").status()).isEqualTo(RunStatus.MEMORY_LIMIT);
        assertThat(runner.run("memoryerror").status()).isEqualTo(RunStatus.MEMORY_LIMIT);
        RunResult flood = runner.run("flood");
        assertThat(flood.status()).isEqualTo(RunStatus.OUTPUT_TRUNCATED);
        assertThat(flood.stdout()).hasSize(65_536);
        assertThat(flood.stdoutTruncated()).isTrue();
        assertThat(engine.containers).isEmpty();
    }

    @Test
    void theTimeoutGivenToWaitIsTheTenSecondLimit() {
        assertThat(props(null).timeout()).isEqualTo(Duration.ofSeconds(10));
    }

    @Test
    void aFailingDockerStepStillRemovesTheContainer() {
        PythonRunner runner = new PythonRunner(props(null), engine, new ContainerJournal(""));
        for (String step : List.of("start", "wait", "logs")) {
            engine.failOn = step;
            RunResult result = runner.run("print(1)");
            assertThat(result.status()).as(step).isEqualTo(RunStatus.RUNNER_UNAVAILABLE);
            assertThat(engine.containers).as(step).isEmpty();
        }
        engine.failOn = "create";
        assertThat(runner.run("print(1)").status()).isEqualTo(RunStatus.RUNNER_UNAVAILABLE);
        assertThat(engine.containers).isEmpty();
    }

    @Test
    void aContainerWhoseDeletionFailedIsRemovedByThePeriodicCleanup(@TempDir Path dir) throws Exception {
        ContainerJournal journal = new ContainerJournal(dir.toString());
        PythonRunner runner = new PythonRunner(props(null), engine, journal);
        engine.removeFailures = 1;
        assertThat(runner.run("print(1)").status()).isEqualTo(RunStatus.OK);
        assertThat(engine.containers).hasSize(1);
        assertThat(journal.names()).containsExactlyElementsOf(engine.containers);
        assertThat(Files.readString(dir.resolve("containers.txt"))).contains("learnai-run-");

        // service redémarré : le journal sur le volume retrouve l'orphelin, le nettoyage le supprime
        PythonRunner restarted = new PythonRunner(props(null), engine, new ContainerJournal(dir.toString()));
        assertThat(restarted.sweep()).isEqualTo(1);
        assertThat(engine.containers).isEmpty();
        assertThat(new ContainerJournal(dir.toString()).names()).isEmpty();
    }

    @Test
    void theCleanupNeverTouchesARunInProgress() throws Exception {
        PythonRunner runner = new PythonRunner(props(null), engine, new ContainerJournal(""));
        engine.gate = new CountDownLatch(1);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<RunResult> pending = pool.submit(() -> runner.run("print(1)"));
            while (engine.concurrent.get() == 0) {
                Thread.sleep(5);
            }
            assertThat(runner.sweep()).isZero();
            assertThat(engine.containers).hasSize(1);
            engine.gate.countDown();
            assertThat(pending.get().status()).isEqualTo(RunStatus.OK);
            assertThat(engine.containers).isEmpty();
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void atMostFourRunsAtOnceAndTheFifthGetsRunnerBusyAfterWaiting() throws Exception {
        PythonRunner runner = new PythonRunner(props(Duration.ofMillis(300)), engine, new ContainerJournal(""));
        engine.gate = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(5);
        try {
            List<Future<RunResult>> running = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                running.add(pool.submit(() -> runner.run("print(1)")));
            }
            while (engine.concurrent.get() < 4) {
                Thread.sleep(5);
            }
            assertThat(runner.running()).isEqualTo(4);
            long before = System.nanoTime();
            RunResult busy = pool.submit(() -> runner.run("print(1)")).get();
            long waited = (System.nanoTime() - before) / 1_000_000;
            assertThat(busy.status()).isEqualTo(RunStatus.RUNNER_BUSY);
            assertThat(waited).isGreaterThanOrEqualTo(250);
            assertThat(engine.calls.stream().filter("create"::equals).count()).isEqualTo(4);
            engine.gate.countDown();
            for (Future<RunResult> f : running) {
                assertThat(f.get().status()).isEqualTo(RunStatus.OK);
            }
            assertThat(engine.maxConcurrent.get()).isEqualTo(4);
            assertThat(runner.run("print(1)").status()).isEqualTo(RunStatus.OK);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void aWaitingRunStartsAsSoonAsASlotIsFreedWithinFiveSeconds() throws Exception {
        PythonRunner runner = new PythonRunner(props(null), engine, new ContainerJournal(""));
        assertThat(props(null).queueWait()).isEqualTo(Duration.ofSeconds(5));
        engine.gate = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(5);
        try {
            for (int i = 0; i < 4; i++) {
                pool.submit(() -> runner.run("print(1)"));
            }
            while (engine.concurrent.get() < 4) {
                Thread.sleep(5);
            }
            Future<RunResult> fifth = pool.submit(() -> runner.run("print(1)"));
            Thread.sleep(200);
            engine.gate.countDown();
            assertThat(fifth.get().status()).isEqualTo(RunStatus.OK);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void storyThreeThirtyNineOnlyAValidationContainerGetsTheLoadingBudget() {
        PythonRunner runner = new PythonRunner(props(null), engine, new ContainerJournal(""));
        engine.behaviour = code -> FakeDockerEngine.Outcome.exit(0, "", "");
        runner.run("print('ok')");
        assertThat(engine.lastTimeout).isEqualTo(Duration.ofSeconds(10));
        runner.validate("{}", "ab\n".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        assertThat(engine.lastTimeout).isEqualTo(Duration.ofSeconds(15));
    }
}
