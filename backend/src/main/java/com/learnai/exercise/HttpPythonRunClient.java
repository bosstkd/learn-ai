package com.learnai.exercise;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Story #250 : client HTTP du service d'exécution ({@code POST <url>/api/runs {code}}, JSON UTF-8). Délai CLIENT
 * {@code app.python-runner.client-timeout} (15 s : 10 s d'exécution + 5 s d'attente d'une place au plus côté
 * service). 200 => issue de l'exécution ; 503 RUNNER_BUSY => occupé ; toute autre réponse, panne réseau ou délai =>
 * RUNNER_UNAVAILABLE (journalisé, jamais d'exception).
 */
public class HttpPythonRunClient implements PythonRunClient {

    private static final Logger LOG = LoggerFactory.getLogger(HttpPythonRunClient.class);

    private final URI endpoint;
    private final Duration timeout;
    private final ObjectMapper mapper;
    private final HttpClient http;

    public HttpPythonRunClient(String baseUrl, Duration timeout, ObjectMapper mapper) {
        this.endpoint = URI.create(baseUrl.replaceAll("/+$", "") + "/api/runs");
        this.timeout = timeout;
        this.mapper = mapper;
        this.http = HttpClient.newBuilder().connectTimeout(timeout).version(HttpClient.Version.HTTP_1_1).build();
    }

    @Override
    public PythonRunOutcome run(String code) {
        try {
            byte[] body = mapper.writeValueAsBytes(Map.of("code", code));
            HttpRequest request = HttpRequest.newBuilder(endpoint).timeout(timeout)
                    .header("Content-Type", "application/json; charset=utf-8")
                    .header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(body)).build();
            HttpResponse<byte[]> response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
            return outcomeOf(response.statusCode(), response.body());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return PythonRunOutcome.unavailable();
        } catch (Exception e) {
            LOG.warn("python runner {} unreachable: {}", endpoint, e.toString());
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
