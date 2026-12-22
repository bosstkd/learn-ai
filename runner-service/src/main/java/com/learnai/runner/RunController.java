package com.learnai.runner;

import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * POST /api/runs {code} : 200 + RunResult pour toute exécution menée à son terme (OK, SYNTAX_ERROR, RUNTIME_ERROR,
 * TIMEOUT, MEMORY_LIMIT, OUTPUT_TRUNCATED) ; 503 + RunResult RUNNER_BUSY (Retry-After 1) ou RUNNER_UNAVAILABLE ;
 * 400 {status: INVALID_CODE} si le code est absent, trop long ou contient un octet nul.
 * POST /api/validations (story #251) : même contrat de réponse, harnais de validation (voir {@link #validate}).
 * GET /api/health : 200 {status UP, docker UP|UNAVAILABLE, authentication REQUIRED|MISSING_TOKEN|DISABLED,
 * preload {budgetMs, measured, lastMs, maxMs, p90Ms, overBudget, withinBudget} (story #351), …}.
 * Story #254 : toute route sauf la santé exige l'en-tête {@link RunnerAuthentication#HEADER}.
 */
@RestController
public class RunController {
    private final PythonRunner runner;
    private final DockerEngine engine;
    private final RunnerProperties properties;
    private final RunnerAuthentication authentication;
    private final PreloadMeasurements preload;

    public RunController(PythonRunner runner, DockerEngine engine, RunnerProperties properties,
                         RunnerAuthentication authentication, PreloadMeasurements preload) {
        this.runner = runner;
        this.engine = engine;
        this.properties = properties;
        this.authentication = authentication;
        this.preload = preload;
    }

    public record RunRequest(String code) {
    }

    /**
     * Story #251 : VALIDATION par les tests cachés : {@code code} de l'apprenant, {@code tests} (code Python de chaque
     * test caché, dans l'ordre), {@code token} (hexadécimal 32..128, écrit sur l'entrée standard du harnais AVANT le
     * chargement du code), {@code testTimeoutMs} (délai par test). Réponse = {@link RunResult} brut : la ligne signée
     * par le jeton est dans stdout, c'est au client de la filtrer.
     */
    public record ValidationRequest(String code, java.util.List<String> tests, String token, Integer testTimeoutMs,
                                    Boolean details) {
        public ValidationRequest(String code, java.util.List<String> tests, String token, Integer testTimeoutMs) {
            this(code, tests, token, testTimeoutMs, null);
        }
    }

    public static final int MAX_TESTS = 30;
    private static final java.util.regex.Pattern TOKEN = java.util.regex.Pattern.compile("[0-9a-f]{32,128}");

    @PostMapping("/api/validations")
    public ResponseEntity<?> validate(@RequestBody(required = false) ValidationRequest request) {
        String problem = validationProblem(request, properties.maxCodeLength());
        if (problem != null) {
            return ResponseEntity.badRequest().body(Map.of("status", "INVALID_CODE", "message", problem));
        }
        long deadline = Math.max(500, properties.timeout().toMillis() - 700);
        int perTest = request.testTimeoutMs() == null ? 2000 : request.testTimeoutMs();
        perTest = (int) Math.max(100, Math.min(perTest, deadline));
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("code", request.code());
        payload.put("tests", request.tests());
        payload.put("testTimeoutMs", perTest);
        payload.put("deadlineMs", deadline);
        // Story #339 : budget propre au chargement des bibliothèques (validate.py : seul l'excédent réduit l'échéance)
        payload.put("preloadMs", properties.preloadAllowance().toMillis());
        if (Boolean.TRUE.equals(request.details())) {
            // Story #254 : tests VISIBLES d'un exercice noté : messages et sortie de l'apprenant dans la ligne signée.
            payload.put("details", true);
        }
        String json;
        try {
            json = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(payload);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
        RunResult result = runner.validate(json,
                (request.token() + "\n").getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        preload.record(result.stdout(), request.token()); // story #351 : chargement mesuré à chaque validation
        return answer(result);
    }

    /** Raison de refuser une demande de validation (null = acceptable). Pur. */
    static String validationProblem(ValidationRequest request, int maxCodeLength) {
        if (request == null || request.code() == null || request.code().length() > maxCodeLength
                || request.code().indexOf('\0') >= 0) {
            return "Send the program as \"code\" (" + maxCodeLength + " characters at most, no null byte).";
        }
        if (request.tests() == null || request.tests().isEmpty() || request.tests().size() > MAX_TESTS) {
            return "Send 1 to " + MAX_TESTS + " tests.";
        }
        for (String test : request.tests()) {
            if (test == null || test.isBlank() || test.length() > maxCodeLength || test.indexOf('\0') >= 0) {
                return "Each test is Python code of at most " + maxCodeLength + " characters.";
            }
        }
        if (request.token() == null || !TOKEN.matcher(request.token()).matches()) {
            return "The token is 32 to 128 lowercase hexadecimal characters.";
        }
        return null;
    }

    private static ResponseEntity<?> answer(RunResult result) {
        return switch (result.status()) {
            case RUNNER_BUSY -> ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).header("Retry-After", "1").body(result);
            case RUNNER_UNAVAILABLE -> ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(result);
            default -> ResponseEntity.ok(result);
        };
    }

    @PostMapping("/api/runs")
    public ResponseEntity<?> run(@RequestBody(required = false) RunRequest request) {
        String code = request == null ? null : request.code();
        if (code == null || code.length() > properties.maxCodeLength() || code.indexOf('\0') >= 0) {
            return ResponseEntity.badRequest().body(Map.of("status", "INVALID_CODE",
                    "message", "Send the program as \"code\" (" + properties.maxCodeLength()
                            + " characters at most, no null byte)."));
        }
        RunResult result = runner.run(code);
        return switch (result.status()) {
            case RUNNER_BUSY -> ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).header("Retry-After", "1").body(result);
            case RUNNER_UNAVAILABLE -> ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(result);
            default -> ResponseEntity.ok(result);
        };
    }

    @GetMapping("/api/health")
    public Map<String, Object> health() {
        Map<String, Object> health = new LinkedHashMap<>();
        health.put("status", "UP");
        health.put("docker", engine.available() ? "UP" : "UNAVAILABLE");
        health.put("image", properties.image());
        health.put("running", runner.running());
        health.put("maxConcurrent", properties.maxConcurrent());
        health.put("authentication", authentication.state().name());
        health.put("preload", preload.snapshot()); // story #351 : budget de chargement face aux mesures réelles
        return health;
    }
}
