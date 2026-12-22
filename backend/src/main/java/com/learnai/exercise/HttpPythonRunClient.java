package com.learnai.exercise;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Story #250 : client HTTP du service d'exécution ({@code POST <url>/api/runs {code}}, JSON UTF-8). Délai CLIENT
 * {@code app.python-runner.client-timeout} (20 s : 10 s d'exécution + 5 s de chargement des bibliothèques d'une
 * validation (story #339) + 5 s d'attente d'une place au plus côté service). 200 => issue de l'exécution ; 503 RUNNER_BUSY => occupé ; toute autre réponse, panne réseau ou délai =>
 * RUNNER_UNAVAILABLE (journalisé, jamais d'exception).
 */
public class HttpPythonRunClient implements PythonRunClient {

    private static final Logger LOG = LoggerFactory.getLogger(HttpPythonRunClient.class);

    private final URI endpoint;
    private final URI validations;
    private final URI health;
    private final Duration healthCache;
    private volatile boolean lastHealth;
    private volatile long lastHealthAt = Long.MIN_VALUE;
    private final Duration timeout;
    private final ObjectMapper mapper;
    private final HttpClient http;
    private final java.util.function.Supplier<String> token;

    /** Story #254 : en-tête du jeton partagé avec runner-service. */
    public static final String TOKEN_HEADER = "X-Runner-Token";

    public HttpPythonRunClient(String baseUrl, Duration timeout, ObjectMapper mapper) {
        this(baseUrl, timeout, mapper, Duration.ofSeconds(10));
    }

    /** Story #251 : {@code healthCache} = durée pendant laquelle l'état de santé lu est réutilisé (PT0S = jamais). */
    public HttpPythonRunClient(String baseUrl, Duration timeout, ObjectMapper mapper, Duration healthCache) {
        this(baseUrl, timeout, mapper, healthCache, () -> null);
    }

    /**
     * Story #254 : {@code token} = jeton partagé (relu à chaque appel, null = aucun en-tête) envoyé dans
     * {@link #TOKEN_HEADER} ; runner-service refuse (401) toute exécution sans lui.
     */
    public HttpPythonRunClient(String baseUrl, Duration timeout, ObjectMapper mapper, Duration healthCache,
                               java.util.function.Supplier<String> token) {
        this.token = token == null ? () -> null : token;
        String base = baseUrl.replaceAll("/+$", "");
        this.endpoint = URI.create(base + "/api/runs");
        this.validations = URI.create(base + "/api/validations");
        this.health = URI.create(base + "/api/health");
        this.healthCache = healthCache == null || healthCache.isNegative() ? Duration.ZERO : healthCache;
        this.timeout = timeout;
        this.mapper = mapper;
        this.http = HttpClient.newBuilder().connectTimeout(timeout).version(HttpClient.Version.HTTP_1_1).build();
    }

    @Override
    public PythonRunOutcome run(String code) {
        return post(endpoint, Map.of("code", code));
    }

    @Override
    public PythonRunOutcome validate(String code, List<String> tests, String token, int testTimeoutMs) {
        return validate(code, tests, token, testTimeoutMs, false);
    }

    @Override
    public PythonRunOutcome validate(String code, List<String> tests, String token, int testTimeoutMs,
                                     boolean details) {
        Map<String, Object> payload = new java.util.LinkedHashMap<>(
                Map.of("code", code, "tests", tests, "token", token, "testTimeoutMs", testTimeoutMs));
        if (details) {
            payload.put("details", true);
        }
        return post(validations, payload);
    }

    /**
     * Story #251 : {@code GET <url>/api/health} : 200, {@code status} UP et moteur Docker non indisponible ; résultat
     * gardé {@code healthCache} ; toute panne = indisponible.
     */
    @Override
    public boolean available() {
        long now = System.nanoTime();
        if (lastHealthAt != Long.MIN_VALUE && now - lastHealthAt < healthCache.toNanos()) {
            return lastHealth;
        }
        boolean up;
        try {
            HttpResponse<byte[]> response = http.send(HttpRequest.newBuilder(health)
                    .timeout(Duration.ofSeconds(2)).GET().build(), HttpResponse.BodyHandlers.ofByteArray());
            JsonNode json = mapper.readTree(new String(response.body(), StandardCharsets.UTF_8));
            up = response.statusCode() == 200 && json != null && "UP".equals(json.path("status").asText())
                    && !"UNAVAILABLE".equals(json.path("docker").asText())
                    && !"MISSING_TOKEN".equals(json.path("authentication").asText());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            up = false;
        } catch (Exception e) {
            up = false;
        }
        lastHealth = up;
        lastHealthAt = now;
        return up;
    }

    private PythonRunOutcome post(URI target, Map<String, ?> payload) {
        try {
            byte[] body = mapper.writeValueAsBytes(payload);
            HttpRequest.Builder builder = HttpRequest.newBuilder(target).timeout(timeout)
                    .header("Content-Type", "application/json; charset=utf-8")
                    .header("Accept", "application/json");
            String secret = token.get();
            if (secret != null && !secret.isBlank()) {
                builder.header(TOKEN_HEADER, secret);
            }
            HttpRequest request = builder.POST(HttpRequest.BodyPublishers.ofByteArray(body)).build();
            HttpResponse<byte[]> response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
            return outcomeOf(response.statusCode(), response.body());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return PythonRunOutcome.unavailable();
        } catch (Exception e) {
            LOG.warn("python runner {} unreachable: {}", target, e.toString());
            return PythonRunOutcome.unavailable();
        }
    }

    /** Issue d'après la réponse HTTP du service (pur, hors lecture JSON). */
    PythonRunOutcome outcomeOf(int status, byte[] body) {
        try {
            JsonNode json = mapper.readTree(new String(body == null ? new byte[0] : body, StandardCharsets.UTF_8));
            String runStatus = json == null ? null : json.path("status").asText(null);
            if (status == 503 && PythonRunOutcome.RUNNER_BUSY.equals(runStatus)) {
                return PythonRunOutcome.busy();
            }
            if (status == 401) {
                LOG.warn("python runner refused the token (PYTHON_RUNNER_TOKEN[_FILE] / RUNNER_API_TOKEN[_FILE])");
                return PythonRunOutcome.unavailable();
            }
            if (status != 200 || runStatus == null) {
                LOG.warn("python runner answered {} ({})", status, runStatus);
                return PythonRunOutcome.unavailable();
            }
            JsonNode exit = json.path("exitCode");
            return new PythonRunOutcome(runStatus, exit.isInt() ? exit.asInt() : null,
                    json.path("stdout").asText(""), json.path("stderr").asText(""),
                    json.path("stdoutTruncated").asBoolean(false), json.path("stderrTruncated").asBoolean(false),
                    json.path("durationMs").asLong(0));
        } catch (Exception e) {
            LOG.warn("python runner answered {} with an unreadable body: {}", status, e.toString());
            return PythonRunOutcome.unavailable();
        }
    }
}
