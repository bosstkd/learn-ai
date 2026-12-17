package com.learnai.exercise;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Story #263 : CODE_ENGINE=runner = runner-service seul (exercice noté, Run, Validate), auto = repli bac à sable. */
class CodeEngineTest {

    /** Faux moteur noté qui note ses appels. */
    static final class Engine implements CodeRunner {
        final String name;
        boolean up;
        final List<String> calls = new ArrayList<>();

        Engine(String name, boolean up) {
            this.name = name;
            this.up = up;
        }

        @Override
        public boolean available() {
            return up;
        }

        @Override
        public RunReport run(String code, List<CodeExercise.Test> tests, Duration timeout) {
            calls.add(code);
            return new RunReport(Status.OK, 0, 0, List.of(), null, "", false, 1, null, name);
        }
    }

    /** Faux client Run/Validate. */
    static final class Client implements PythonRunClient {
        boolean up;
        final List<String> calls = new ArrayList<>();

        Client(boolean up) {
            this.up = up;
        }

        @Override
        public PythonRunOutcome run(String code) {
            calls.add(code);
            return new PythonRunOutcome("OK", 0, "", "", false, false, 1);
        }

        @Override
        public PythonRunOutcome validate(String code, List<String> tests, String token, int ms, boolean details) {
            calls.add(code);
            return new PythonRunOutcome("OK", 0, "", "", false, false, 1);
        }

        @Override
        public boolean available() {
            return up;
        }
    }

    @Test
    void theModeIsReadStrictly() {
        assertThat(CodeEngine.parse(null)).isEqualTo(CodeEngine.AUTO);
        assertThat(CodeEngine.parse(" ")).isEqualTo(CodeEngine.AUTO);
        assertThat(CodeEngine.parse("Runner")).isEqualTo(CodeEngine.RUNNER);
        assertThatThrownBy(() -> CodeEngine.parse("sandbox")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void withTheRunnerEngineTheGradedExerciseNeverFallsBackToTheSandbox() {
        Engine runner = new Engine(CodeRunner.RUNNER_SERVICE, true);
        Engine sandbox = new Engine("SANDBOX", true);
        CodeRunner graded = CodeSandboxConfig.codeRunnerFor(CodeEngine.RUNNER, runner, sandbox);
        assertThat(graded.run("a", List.of(), Duration.ofSeconds(1)).engine()).isEqualTo(CodeRunner.RUNNER_SERVICE);
        runner.up = false;
        assertThat(graded.available()).isFalse();
        assertThatThrownBy(() -> graded.run("b", List.of(), Duration.ofSeconds(1)))
                .isInstanceOf(CodeSandboxUnavailableException.class);
        assertThat(sandbox.calls).isEmpty();
        assertThat(runner.calls).containsExactly("a");
    }

    @Test
    void inAutoModeTheSandboxRemainsTheFallbackWithoutDocker() {
        Engine runner = new Engine(CodeRunner.RUNNER_SERVICE, false);
        Engine sandbox = new Engine("SANDBOX", true);
        CodeRunner graded = CodeSandboxConfig.codeRunnerFor(CodeEngine.AUTO, runner, sandbox);
        assertThat(graded.run("a", List.of(), Duration.ofSeconds(1)).engine()).isEqualTo("SANDBOX");
        runner.up = true;
        assertThat(graded.run("b", List.of(), Duration.ofSeconds(1)).engine()).isEqualTo(CodeRunner.RUNNER_SERVICE);
    }

    @Test
    void runAndValidateFollowTheSameRule() {
        Client runner = new Client(false);
        Client sandbox = new Client(true);
        PythonRunClient single = PythonRunConfig.pythonRunClientFor(CodeEngine.RUNNER, runner, sandbox);
        assertThat(single.available()).isFalse();
        assertThat(single.run("x").status()).isEqualTo(PythonRunOutcome.RUNNER_UNAVAILABLE);
        assertThat(single.validate("x", List.of("t"), "ab", 100, false).status())
                .isEqualTo(PythonRunOutcome.RUNNER_UNAVAILABLE);
        assertThat(sandbox.calls).isEmpty();
        PythonRunClient auto = PythonRunConfig.pythonRunClientFor(CodeEngine.AUTO, runner, sandbox);
        assertThat(auto.run("y").status()).isEqualTo("OK");
        assertThat(sandbox.calls).containsExactly("y");
    }
}
