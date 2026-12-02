package com.learnai.health;

import java.util.Map;
import org.springframework.boot.actuate.health.HealthComponent;
import org.springframework.boot.actuate.health.HealthEndpoint;
import org.springframework.boot.actuate.health.Status;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Endpoint de santé public, joignable derrière Nginx sous {@code /api/health} :
 * 200 {"status":"UP"} si le backend et MongoDB répondent, 503 sinon. Aucun détail n'est exposé.
 */
@RestController
public class HealthController {

    public static final String PATH = "/api/health";

    private final HealthEndpoint healthEndpoint;

    public HealthController(HealthEndpoint healthEndpoint) {
        this.healthEndpoint = healthEndpoint;
    }

    @GetMapping(PATH)
    public ResponseEntity<Map<String, String>> health() {
        HealthComponent health = healthEndpoint.health();
        Status status = health == null ? Status.UNKNOWN : health.getStatus();
        HttpStatus code = Status.UP.equals(status) ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE;
        return ResponseEntity.status(code).body(Map.of("status", status.getCode()));
    }
}
