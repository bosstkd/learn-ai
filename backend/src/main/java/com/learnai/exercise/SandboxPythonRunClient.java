package com.learnai.exercise;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Story #254 : boutons « Run » et « Validate » exécutés par le BAC À SABLE (service {@code sandbox}, isolation du
 * noyau Landlock/gVisor, sans Docker) quand runner-service n'a pas de moteur Docker : c'est le cas de
 * l'environnement DevPilot, qui interdit le montage du socket de l'hôte. Même contrat que le service d'exécution :
 * <ul>
 *   <li>run : travail {@code kind: run} => statut OK|SYNTAX_ERROR|RUNTIME_ERROR|TIMEOUT|MEMORY_LIMIT|OUTPUT_TRUNCATED,
 *   sorties séparées (au plus 4 000 caractères chacune), trace au format {@code <learner>} ;</li>
 *   <li>validate : travail {@code kind: validation} (chaque fonction test_… appelée) ; les statuts du bac à sable
 *   (lignes signées par un jeton du serveur, jamais par le code de l'apprenant) sont remis sous la forme de la
 *   ligne signée par le jeton du backend, lue ensuite par {@link ValidationReport} comme celle de runner-service.</li>
 * </ul>
 * Ne lève jamais d'exception : bac à sable arrêté ou sans réponse => RUNNER_UNAVAILABLE.
 */
public class SandboxPythonRunClient implements PythonRunClient {

    private final SandboxQueueRunner sandbox;
    private final Duration timeout;

    public SandboxPythonRunClient(SandboxQueueRunner sandbox, Duration timeout) {
        this.sandbox = sandbox;
        this.timeout = timeout;
    }

    @Override
    public boolean available() {
        return sandbox.available();
    }

    @Override
    public PythonRunOutcome run(String code) {
        JsonNode node;
        try {
            node = sandbox.submit("run", code, List.of(), timeout);
        } catch (CodeSandboxUnavailableException e) {
            return PythonRunOutcome.unavailable();
        }
        return runOutcome(node);
    }

    /** Issue d'une exécution libre d'après le résultat du bac à sable (pur). */
    static PythonRunOutcome runOutcome(JsonNode node) {
        JsonNode run = node.path("run");
        if (!run.isObject()) {
            return PythonRunOutcome.unavailable();
        }
        JsonNode exit = run.path("exitCode");
        return new PythonRunOutcome(run.path("status").asText(PythonRunOutcome.RUNNER_UNAVAILABLE),
                exit.isInt() ? exit.asInt() : null, run.path("stdout").asText(""), run.path("stderr").asText(""),
                run.path("stdoutTruncated").asBoolean(false), run.path("stderrTruncated").asBoolean(false),
                node.path("durationMs").asLong(0));
    }

    @Override
    public PythonRunOutcome validate(String code, List<String> tests, String token, int testTimeoutMs) {
        return validate(code, tests, token, testTimeoutMs, false);
    }

    @Override
    public PythonRunOutcome validate(String code, List<String> tests, String token, int testTimeoutMs,
                                     boolean details) {
        List<CodeExercise.Test> jobs = new ArrayList<>();
        for (int i = 0; i < tests.size(); i++) {
            jobs.add(new CodeExercise.Test("hidden-" + (i + 1), tests.get(i)));
        }
        JsonNode node;
        try {
            node = sandbox.submit("validation", code, jobs, timeout);
        } catch (CodeSandboxUnavailableException e) {
            return PythonRunOutcome.unavailable();
        }
        return new PythonRunOutcome(PythonRunOutcome.OK, 0, signedLine(node, token, tests.size()), "", false, false,
                node.path("durationMs").asLong(0));
    }

    /** Ligne signée au format de {@code python-runner/validate.py} d'après le résultat du bac à sable (pur). */
    static String signedLine(JsonNode node, String token, int count) {
        StringBuilder statuses = new StringBuilder();
        JsonNode tests = node.path("tests");
        for (int i = 0; i < count; i++) {
            String status = tests.path(i).path("status").asText("");
            if (!ValidationReport.STATUSES.contains(status)) {
                status = "timeout".equals(node.path("status").asText()) ? "TIMEOUT" : "EXCEPTION";
            }
            statuses.append(i == 0 ? "" : ",").append('"').append(status).append('"');
        }
        String load = node.path("loadStatus").asText("");
        if (!ValidationReport.STATUSES.contains(load)) {
            load = "timeout".equals(node.path("status").asText()) && tests.size() == 0 ? "TIMEOUT"
                    : ValidationReport.PASSED;
        }
        return ValidationReport.MARKER + " " + token + " {\"load\":\"" + load + "\",\"tests\":[" + statuses + "]}\n";
    }
}
