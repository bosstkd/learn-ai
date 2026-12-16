package com.learnai.exercise;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** Story #254 : exercice noté exécuté par runner-service, routage et repli sur le bac à sable. */
class RunnerCodeRunnerTest {

    private static final List<CodeExercise.Test> TESTS = List.of(new CodeExercise.Test("first", "assert f() == 1"),
            new CodeExercise.Test("second", "x = f()\nassert x == 2, 'f() should be 2'"));

    private static Optional<ValidationReport> signed(String json) {
        return ValidationReport.parse(ValidationReport.MARKER + " " + "ab".repeat(16) + " " + json, "ab".repeat(16), 2);
    }

    @Test
    void visibleTestsBecomeTestFunctions() {
        assertThat(RunnerCodeRunner.asTestFunction("x = f()\nassert x == 2"))
                .isEqualTo("def test_visible():\n    x = f()\n    assert x == 2\n    pass\n");
    }

    @Test
    void theSignedDetailedLineGivesStatusesMessagesAndOutput() {
        CodeRunner.RunReport report = RunnerCodeRunner.report(new PythonRunOutcome("OK", 0, "", "", false, false, 30),
                signed("{\"load\":\"PASSED\",\"tests\":[\"PASSED\",\"ASSERTION\"],\"loadMessage\":null,"
                        + "\"messages\":[null,\"f() should be 2\"],\"output\":\"hello\\n\",\"outputTruncated\":false}"),
                TESTS);
        assertThat(report.passed()).isEqualTo(1);
        assertThat(report.tests().get(1)).isEqualTo(new CodeRunner.TestOutcome("second", false, "f() should be 2",
                "ASSERTION"));
        assertThat(report.output()).isEqualTo("hello\n");
        assertThat(report.code()).isNull();
        assertThat(report.engine()).isEqualTo(CodeRunner.RUNNER_SERVICE);
        assertThat(report.status()).isEqualTo(CodeRunner.Status.OK);
    }

    @Test
    void aSyntaxErrorFailsEveryTestWithItsCode() {
        CodeRunner.RunReport report = RunnerCodeRunner.report(new PythonRunOutcome("OK", 0, "", "", false, false, 3),
                signed("{\"load\":\"SYNTAX_ERROR\",\"tests\":[\"SYNTAX_ERROR\",\"SYNTAX_ERROR\"],"
                        + "\"loadMessage\":\"SyntaxError: invalid syntax (line 1)\",\"messages\":[null,null],"
                        + "\"output\":\"\",\"outputTruncated\":false}"), TESTS);
        assertThat(report.code()).isEqualTo("CODE_RUN_SYNTAX_ERROR");
        assertThat(report.error()).contains("line 1");
        assertThat(report.tests()).allMatch(t -> t.message().startsWith("Your code did not run: SyntaxError"));
    }

    @Test
    void withoutSignedLineNothingPassesAndTheContainerOutcomeIsReported() {
        CodeRunner.RunReport timeout = RunnerCodeRunner.report(
                new PythonRunOutcome("TIMEOUT", null, "FAKE PASSED", "", false, false, 10_000), Optional.empty(), TESTS);
        assertThat(timeout.passed()).isZero();
        assertThat(timeout.status()).isEqualTo(CodeRunner.Status.TIMEOUT);
        assertThat(timeout.code()).isEqualTo("CODE_RUN_TIMEOUT");
        assertThat(timeout.tests()).allMatch(t -> "TIMEOUT".equals(t.status()));
        CodeRunner.RunReport memory = RunnerCodeRunner.report(
                new PythonRunOutcome("MEMORY_LIMIT", 137, "", "", false, false, 1), Optional.empty(), TESTS);
        assertThat(memory.code()).isEqualTo("CODE_RUN_MEMORY_LIMIT");
        assertThat(memory.status()).isEqualTo(CodeRunner.Status.ERROR);
    }

    @Test
    void aBusyOrUnavailableRunnerGivesTheSandboxErrors() {
        PythonRunClient busy = new PythonRunClient() {
            @Override
            public PythonRunOutcome run(String code) {
                return PythonRunOutcome.busy();
            }

            @Override
            public PythonRunOutcome validate(String code, List<String> tests, String token, int ms) {
                return PythonRunOutcome.busy();
            }
        };
        assertThatThrownBy(() -> new RunnerCodeRunner(busy).run("x", TESTS, Duration.ofSeconds(10)))
                .isInstanceOf(CodeSandboxUnavailableException.class);
        assertThatThrownBy(() -> new RunnerCodeRunner(PythonRunClient.UNAVAILABLE).run("x", TESTS,
                Duration.ofSeconds(10))).isInstanceOf(CodeSandboxUnavailableException.class);
    }

    @Test
    void routingPrefersTheRunnerServiceThenTheSandbox() {
        CodeRunner.RunReport fromRunner = new CodeRunner.RunReport(CodeRunner.Status.OK, 1, 1, List.of(), null, "",
                false, 1, null, CodeRunner.RUNNER_SERVICE);
        CodeRunner.RunReport fromSandbox = fromRunner.withEngine(CodeRunner.SANDBOX);
        boolean[] runnerUp = {true};
        boolean[] sandboxUp = {true};
        CodeRunner runner = fake(() -> runnerUp[0], fromRunner);
        CodeRunner sandbox = fake(() -> sandboxUp[0], fromSandbox);
        RoutingCodeRunner routing = new RoutingCodeRunner(runner, sandbox);
        assertThat(routing.run("x", TESTS, Duration.ofSeconds(1)).engine()).isEqualTo(CodeRunner.RUNNER_SERVICE);
        runnerUp[0] = false;
        assertThat(routing.run("x", TESTS, Duration.ofSeconds(1)).engine()).isEqualTo(CodeRunner.SANDBOX);
        assertThat(routing.available()).isTrue();
        sandboxUp[0] = false;
        assertThat(routing.available()).isFalse();
        assertThatThrownBy(() -> routing.run("x", TESTS, Duration.ofSeconds(1)))
                .isInstanceOf(CodeSandboxUnavailableException.class);
    }

    private static CodeRunner fake(java.util.function.BooleanSupplier up, CodeRunner.RunReport report) {
        return new CodeRunner() {
            @Override
            public boolean available() {
                return up.getAsBoolean();
            }

            @Override
            public RunReport run(String code, List<CodeExercise.Test> tests, Duration timeout) {
                return report;
            }
        };
    }
}
