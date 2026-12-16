package com.learnai.exercise;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Story #254 : exercice NOTÉ (story #61) exécuté par le service d'exécution isolé runner-service (un conteneur jetable
 * par exécution, image learnai-python-runner) au lieu du bac à sable partagé. Les tests VISIBLES de l'exercice
 * (assertions de premier niveau) deviennent chacun une fonction {@code test_visible()} passée au harnais
 * {@code validate.py} en mode détaillé : statut générique, message de l'assertion et sortie de l'apprenant sont lus
 * dans la SEULE ligne signée par un jeton aléatoire propre à cette exécution ({@link ValidationReport}).
 */
public class RunnerCodeRunner implements CodeRunner {

    private static final String TIME_LIMIT = "Time limit exceeded: the program was stopped.";
    private final PythonRunClient client;

    public RunnerCodeRunner(PythonRunClient client) {
        this.client = client;
    }

    @Override
    public boolean available() {
        return client.available();
    }

    @Override
    public RunReport run(String code, List<CodeExercise.Test> tests, Duration timeout) {
        String token = ExerciseValidationService.newToken();
        List<String> wrapped = tests.stream().map(t -> asTestFunction(t.code())).toList();
        PythonRunOutcome outcome = client.validate(code, wrapped, token, (int) timeout.toMillis(), true);
        if (PythonRunOutcome.RUNNER_BUSY.equals(outcome.status())) {
            throw CodeSandboxUnavailableException.busy();
        }
        if (PythonRunOutcome.RUNNER_UNAVAILABLE.equals(outcome.status())) {
            throw CodeSandboxUnavailableException.unavailable();
        }
        return report(outcome, ValidationReport.parse(outcome.stdout(), token, tests.size()), tests);
    }

    /** Assertions de premier niveau d'un test visible => une fonction de test (lignes indentées). Pur. */
    static String asTestFunction(String testCode) {
        StringBuilder body = new StringBuilder("def test_visible():\n");
        for (String line : testCode.split("\n", -1)) {
            body.append("    ").append(line).append('\n');
        }
        return body.append("    pass\n").toString();
    }

    /** Compte rendu d'après la ligne signée (ou, sans elle, l'issue du conteneur). Pur. */
    static RunReport report(PythonRunOutcome outcome, Optional<ValidationReport> signed, List<CodeExercise.Test> tests) {
        if (signed.isEmpty()) {
            boolean timedOut = PythonRunOutcome.TIMEOUT.equals(outcome.status());
            boolean memory = PythonRunOutcome.MEMORY_LIMIT.equals(outcome.status());
            String status = timedOut ? "TIMEOUT" : memory ? "MEMORY_LIMIT" : "EXCEPTION";
            String message = timedOut ? TIME_LIMIT : memory ? "The program used more memory than allowed."
                    : "The program stopped before the tests could finish.";
            List<TestOutcome> outcomes = tests.stream()
                    .map(t -> new TestOutcome(t.name(), false, message, status)).toList();
            return new RunReport(timedOut ? Status.TIMEOUT : Status.ERROR, 0, tests.size(), outcomes, message, "",
                    false, outcome.durationMs(),
                    timedOut ? "CODE_RUN_TIMEOUT" : memory ? "CODE_RUN_MEMORY_LIMIT" : "CODE_RUN_RUNTIME_ERROR",
                    RUNNER_SERVICE);
        }
        ValidationReport report = signed.get();
        List<TestOutcome> outcomes = new ArrayList<>();
        int passed = 0;
        boolean timedOut = false;
        for (int i = 0; i < tests.size(); i++) {
            String status = report.tests().get(i);
            boolean ok = ValidationReport.PASSED.equals(status);
            passed += ok ? 1 : 0;
            timedOut |= "TIMEOUT".equals(status);
            String message = ok ? "" : "TIMEOUT".equals(status) ? TIME_LIMIT
                    : report.messageOf(i) != null ? report.messageOf(i) : status;
            if (!ok && !ValidationReport.PASSED.equals(report.load())) {
                message = "Your code did not run: " + (report.loadMessage() == null ? report.load() : report.loadMessage());
            }
            outcomes.add(new TestOutcome(tests.get(i).name(), ok, message, status));
        }
        String code = switch (report.load()) {
            case ValidationReport.PASSED -> timedOut ? "CODE_RUN_TIMEOUT"
                    : report.outputTruncated() ? "CODE_RUN_OUTPUT_TRUNCATED" : null;
            case "SYNTAX_ERROR" -> "CODE_RUN_SYNTAX_ERROR";
            case "TIMEOUT" -> "CODE_RUN_TIMEOUT";
            case "MEMORY_LIMIT" -> "CODE_RUN_MEMORY_LIMIT";
            default -> "CODE_RUN_RUNTIME_ERROR";
        };
        String error = ValidationReport.PASSED.equals(report.load()) ? null
                : report.loadMessage() == null ? report.load() : report.loadMessage();
        Status status = "TIMEOUT".equals(report.load()) || timedOut ? Status.TIMEOUT : Status.OK;
        return new RunReport(status, passed, tests.size(), outcomes, error, report.output(), report.outputTruncated(),
                outcome.durationMs(), code, RUNNER_SERVICE);
    }
}
