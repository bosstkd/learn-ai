package com.learnai.exercise;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Bac à sable joint par une FILE DE FICHIERS (story #61) : le conteneur « sandbox » n'a aucun réseau joignable,
 * seul un volume nommé est partagé avec le backend (protocole décrit dans {@code sandbox/sandbox_server.py}).
 * Le travail est écrit à côté puis renommé ({@code jobs/<id>.json}), le résultat attendu dans
 * {@code results/<id>.json} jusqu'au délai + {@link #TRANSPORT_MARGIN} ; sans réponse, le travail encore en file est
 * retiré et 503. Bac à sable arrêté (battement {@code heartbeat} plus vieux que {@code heartbeatMaxAge}) => 503 tout
 * de suite.
 */
public class SandboxQueueRunner implements CodeRunner {

    static final Duration TRANSPORT_MARGIN = Duration.ofSeconds(5);
    private static final long POLL_MILLIS = 50;
    private static final Logger LOG = LoggerFactory.getLogger(SandboxQueueRunner.class);

    private final Path jobs;
    private final Path results;
    private final Path heartbeat;
    private final ObjectMapper mapper;
    private final Clock clock;
    private final Duration heartbeatMaxAge;
    private final Duration transportMargin;

    public SandboxQueueRunner(Path root, ObjectMapper mapper, Clock clock, Duration heartbeatMaxAge) {
        this(root, mapper, clock, heartbeatMaxAge, TRANSPORT_MARGIN);
    }

    SandboxQueueRunner(Path root, ObjectMapper mapper, Clock clock, Duration heartbeatMaxAge,
                       Duration transportMargin) {
        this.jobs = root == null ? null : root.resolve("jobs");
        this.results = root == null ? null : root.resolve("results");
        this.heartbeat = root == null ? null : root.resolve("heartbeat");
        this.mapper = mapper;
        this.clock = clock;
        this.heartbeatMaxAge = heartbeatMaxAge;
        this.transportMargin = transportMargin;
    }

    /** Story #254 : aucun bac à sable configuré ({@code CODE_SANDBOX_DIR} vide) : jamais disponible. */
    public static SandboxQueueRunner disabled(ObjectMapper mapper, Clock clock) {
        return new SandboxQueueRunner(null, mapper, clock, Duration.ofSeconds(15));
    }

    @Override
    public boolean available() {
        if (heartbeat == null) {
            return false;
        }
        try {
            long at = mapper.readTree(heartbeat.toFile()).path("at").asLong(0);
            return at > 0 && clock.millis() - at <= heartbeatMaxAge.toMillis();
        } catch (IOException e) {
            return false;
        }
    }

    @Override
    public RunReport run(String code, List<CodeExercise.Test> tests, Duration timeout) {
        return report(submit("exercise", code, tests, timeout), tests).withEngine(SANDBOX);
    }

    /**
     * Story #254 : dépose un travail ({@code kind} exercise|run|validation, voir {@code sandbox/sandbox_server.py}) et
     * renvoie le résultat BRUT du bac à sable.
     *
     * @throws CodeSandboxUnavailableException bac à sable arrêté, sans réponse ou travail refusé
     */
    JsonNode submit(String kind, String code, List<CodeExercise.Test> tests, Duration timeout) {
        if (!available()) {
            throw CodeSandboxUnavailableException.unavailable();
        }
        String id = UUID.randomUUID().toString();
        Path job = jobs.resolve(id + ".json");
        Path result = results.resolve(id + ".json");
        try {
            ObjectNode payload = request(id, code, tests, timeout);
            if (!"exercise".equals(kind)) {
                payload.put("kind", kind);
            }
            write(job, payload);
        } catch (IOException e) {
            LOG.warn("Cannot queue a code exercise run in {}: {}", jobs, e.toString());
            throw CodeSandboxUnavailableException.unavailable();
        }
        long deadline = System.nanoTime() + timeout.plus(transportMargin).toNanos();
        try {
            while (System.nanoTime() < deadline) {
                if (Files.exists(result)) {
                    JsonNode node = mapper.readTree(result.toFile());
                    Files.deleteIfExists(result);
                    if ("invalid".equals(node.path("status").asText(""))) {
                        LOG.warn("The code sandbox refused a run: {}", node.path("error").asText(""));
                        throw CodeSandboxUnavailableException.unavailable();
                    }
                    return node;
                }
                Thread.sleep(POLL_MILLIS);
            }
        } catch (IOException e) {
            LOG.warn("Unreadable sandbox result {}: {}", result, e.toString());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        try {
            Files.deleteIfExists(job);
            Files.deleteIfExists(result);
        } catch (IOException ignored) {
            // le bac à sable abandonne lui-même les travaux trop anciens
        }
        LOG.warn("The code sandbox did not answer within {}", timeout.plus(transportMargin));
        throw CodeSandboxUnavailableException.unavailable();
    }

    private ObjectNode request(String id, String code, List<CodeExercise.Test> tests, Duration timeout) {
        ObjectNode node = mapper.createObjectNode();
        node.put("id", id);
        node.put("code", code);
        ArrayNode array = node.putArray("tests");
        for (CodeExercise.Test test : tests) {
            array.addObject().put("name", test.name()).put("code", test.code());
        }
        node.put("timeoutSeconds", Math.max(1, timeout.toSeconds()));
        node.put("submittedAt", clock.millis());
        return node;
    }

    private void write(Path job, ObjectNode payload) throws IOException {
        Path tmp = job.resolveSibling(job.getFileName() + ".tmp");
        Files.write(tmp, mapper.writeValueAsBytes(payload));
        try {
            Files.setPosixFilePermissions(tmp, PosixFilePermissions.fromString("rw-------"));
        } catch (UnsupportedOperationException ignored) {
            // système de fichiers non POSIX (développement) : droits par défaut
        }
        Files.move(tmp, job, StandardCopyOption.ATOMIC_MOVE);
    }

    /** Compte rendu du bac à sable ; les tests sont repris dans l'ordre de l'exercice (noms du serveur). Pur. */
    static RunReport report(JsonNode node, List<CodeExercise.Test> tests) {
        String status = node.path("status").asText("");
        if ("invalid".equals(status)) {
            LOG.warn("The code sandbox refused a run: {}", node.path("error").asText(""));
            throw CodeSandboxUnavailableException.unavailable();
        }
        List<TestOutcome> outcomes = new ArrayList<>();
        JsonNode reported = node.path("tests");
        for (int i = 0; i < tests.size(); i++) {
            JsonNode test = reported.path(i);
            boolean ok = test.path("passed").asBoolean(false);
            String testStatus = test.path("status").isTextual() ? test.path("status").asText()
                    : (ok ? "PASSED" : null);
            outcomes.add(new TestOutcome(tests.get(i).name(), ok, test.path("message").asText(""), testStatus));
        }
        int passed = (int) outcomes.stream().filter(TestOutcome::passed).count();
        Status mapped = switch (status) {
            case "ok" -> Status.OK;
            case "timeout" -> Status.TIMEOUT;
            default -> Status.ERROR;
        };
        String error = node.path("error").isTextual() ? node.path("error").asText() : null;
        String code = switch (node.path("loadStatus").asText("")) {
            case "SYNTAX_ERROR" -> "CODE_RUN_SYNTAX_ERROR";
            case "MEMORY_LIMIT" -> "CODE_RUN_MEMORY_LIMIT";
            case "ASSERTION", "EXCEPTION" -> "CODE_RUN_RUNTIME_ERROR";
            default -> null;
        };
        return new RunReport(mapped, passed, tests.size(), outcomes, error, node.path("output").asText(""),
                node.path("outputTruncated").asBoolean(false), node.path("durationMs").asLong(0), code, null);
    }
}
