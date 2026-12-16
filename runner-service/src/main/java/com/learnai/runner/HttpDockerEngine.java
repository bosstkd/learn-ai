package com.learnai.runner;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.OptionalInt;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * API Docker Engine en HTTP vers le PROXY restreint du socket (jamais le socket lui-même). Le délai de « wait » est
 * appliqué au corps de la réponse (le moteur envoie les en-têtes tout de suite, le code de sortie à la fin).
 */
public class HttpDockerEngine implements DockerEngine {
    static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(15);

    private final RunnerProperties properties;
    private final HttpClient client;
    private final ObjectMapper json;

    public HttpDockerEngine(RunnerProperties properties, ObjectMapper json) {
        this.properties = properties;
        this.json = json;
        this.client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3))
                .version(HttpClient.Version.HTTP_1_1).build();
    }

    private URI uri(String path) {
        return URI.create(properties.dockerUrl() + "/" + properties.dockerApiVersion() + path);
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private HttpResponse<String> send(HttpRequest request) {
        try {
            return client.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new DockerEngineException("Docker proxy unreachable: " + e.getClass().getSimpleName(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new DockerEngineException("interrupted", e);
        }
    }

    private static DockerEngineException failure(String operation, HttpResponse<String> response) {
        String body = response.body() == null ? "" : response.body();
        return new DockerEngineException("Docker " + operation + " failed: HTTP " + response.statusCode() + " "
                + body.substring(0, Math.min(300, body.length())).strip());
    }

    @Override
    public void create(String name, Map<String, Object> body) {
        String payload;
        try {
            payload = json.writeValueAsString(body);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        HttpResponse<String> response = send(HttpRequest.newBuilder(uri("/containers/create?name=" + encode(name)))
                .timeout(REQUEST_TIMEOUT).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(payload)).build());
        if (response.statusCode() != 201) {
            throw failure("create", response);
        }
    }

    @Override
    public void start(String name) {
        HttpResponse<String> response = send(HttpRequest.newBuilder(uri("/containers/" + encode(name) + "/start"))
                .timeout(REQUEST_TIMEOUT).POST(HttpRequest.BodyPublishers.noBody()).build());
        if (response.statusCode() != 204 && response.statusCode() != 304) {
            throw failure("start", response);
        }
    }

    @Override
    public OptionalInt await(String name, Duration timeout) {
        HttpRequest request = HttpRequest.newBuilder(uri("/containers/" + encode(name) + "/wait?condition=not-running"))
                .POST(HttpRequest.BodyPublishers.noBody()).build();
        CompletableFuture<HttpResponse<String>> pending =
                client.sendAsync(request, HttpResponse.BodyHandlers.ofString());
        HttpResponse<String> response;
        try {
            response = pending.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            pending.cancel(true);
            return OptionalInt.empty();
        } catch (ExecutionException e) {
            throw new DockerEngineException("Docker proxy unreachable during wait", e.getCause());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            pending.cancel(true);
            throw new DockerEngineException("interrupted", e);
        }
        if (response.statusCode() != 200) {
            throw failure("wait", response);
        }
        try {
            JsonNode node = json.readTree(response.body());
            return OptionalInt.of(node.path("StatusCode").asInt(-1));
        } catch (IOException e) {
            throw new DockerEngineException("unreadable wait answer", e);
        }
    }

    @Override
    public DockerLogs.Captured logs(String name, int maxBytesPerStream) {
        HttpRequest request = HttpRequest.newBuilder(uri("/containers/" + encode(name) + "/logs?stdout=1&stderr=1"))
                .timeout(REQUEST_TIMEOUT).GET().build();
        try {
            HttpResponse<InputStream> response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream in = response.body()) {
                if (response.statusCode() != 200) {
                    throw new DockerEngineException("Docker logs failed: HTTP " + response.statusCode());
                }
                return DockerLogs.read(in, maxBytesPerStream);
            }
        } catch (IOException e) {
            throw new DockerEngineException("Docker proxy unreachable during logs", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new DockerEngineException("interrupted", e);
        }
    }

    @Override
    public boolean remove(String name) {
        HttpResponse<String> response = send(HttpRequest.newBuilder(uri("/containers/" + encode(name) + "?force=1&v=1"))
                .timeout(REQUEST_TIMEOUT).DELETE().build());
        if (response.statusCode() == 204) {
            return true;
        }
        if (response.statusCode() == 404) {
            return false;
        }
        throw failure("delete", response);
    }

    @Override
    public boolean available() {
        try {
            HttpResponse<String> response = client.send(HttpRequest.newBuilder(URI.create(properties.dockerUrl() + "/healthz"))
                    .timeout(Duration.ofSeconds(3)).GET().build(), HttpResponse.BodyHandlers.ofString());
            return response.statusCode() == 200 && json.readTree(response.body()).path("upstream").asBoolean(false);
        } catch (IOException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
