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
 * GET /api/health : 200 {status UP, docker UP|UNAVAILABLE, …}.
 */
@RestController
public class RunController {
    private final PythonRunner runner;
    private final DockerEngine engine;
    private final RunnerProperties properties;

    public RunController(PythonRunner runner, DockerEngine engine, RunnerProperties properties) {
        this.runner = runner;
        this.engine = engine;
        this.properties = properties;
    }

    public record RunRequest(String code) {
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
        return health;
    }
}
