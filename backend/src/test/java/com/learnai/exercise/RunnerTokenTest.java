package com.learnai.exercise;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Story #254 : le backend s'authentifie auprès de runner-service par un jeton partagé (en-tête X-Runner-Token), lu ou
 * généré dans le fichier du volume runner-secret ; un refus (401) ou un service sans jeton = indisponible.
 */
class RunnerTokenTest {

    private static final String TOKEN = "t".repeat(40);
    private final ObjectMapper mapper = new ObjectMapper();
    private final Map<String, String> headers = new ConcurrentHashMap<>();
    private final Map<String, String> bodies = new ConcurrentHashMap<>();
    private HttpServer server;

    private String serve(String healthBody) throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        for (String path : List.of("/api/runs", "/api/validations")) {
            server.createContext(path, exchange -> {
                String presented = exchange.getRequestHeaders().getFirst(HttpPythonRunClient.TOKEN_HEADER);
                headers.put(path, presented == null ? "" : presented);
                bodies.put(path, new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                boolean ok = TOKEN.equals(presented);
                byte[] body = (ok ? "{\"status\":\"OK\",\"exitCode\":0,\"stdout\":\"ok\\n\"}"
                        : "{\"status\":\"UNAUTHORIZED\"}").getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(ok ? 200 : 401, body.length);
                exchange.getResponseBody().write(body);
                exchange.close();
            });
        }
        server.createContext("/api/health", exchange -> {
            byte[] body = healthBody.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void theTokenIsSentAndARefusalMeansUnavailable() throws Exception {
        String url = serve("{\"status\":\"UP\",\"docker\":\"UP\",\"authentication\":\"REQUIRED\"}");
        HttpPythonRunClient good = new HttpPythonRunClient(url, Duration.ofSeconds(5), mapper, Duration.ZERO,
                () -> TOKEN);
        assertThat(good.run("print('ok')").status()).isEqualTo("OK");
        assertThat(headers.get("/api/runs")).isEqualTo(TOKEN);
        assertThat(good.validate("x", List.of("def test_a(): pass"), "ab".repeat(16), 1000, true).status())
                .isEqualTo("OK");
        assertThat(mapper.readTree(bodies.get("/api/validations")).path("details").asBoolean()).isTrue();
        good.validate("x", List.of("def test_a(): pass"), "ab".repeat(16), 1000);
        assertThat(mapper.readTree(bodies.get("/api/validations")).has("details")).isFalse();
        HttpPythonRunClient wrong = new HttpPythonRunClient(url, Duration.ofSeconds(5), mapper, Duration.ZERO,
                () -> "w".repeat(40));
        assertThat(wrong.run("x").status()).isEqualTo(PythonRunOutcome.RUNNER_UNAVAILABLE);
        HttpPythonRunClient none = new HttpPythonRunClient(url, Duration.ofSeconds(5), mapper);
        assertThat(none.run("x").status()).isEqualTo(PythonRunOutcome.RUNNER_UNAVAILABLE);
        assertThat(headers.get("/api/runs")).isEmpty();
        assertThat(good.available()).isTrue();
    }

    @Test
    void aRunnerStillWaitingForItsTokenIsNotAvailable() throws Exception {
        String url = serve("{\"status\":\"UP\",\"docker\":\"UP\",\"authentication\":\"MISSING_TOKEN\"}");
        assertThat(new HttpPythonRunClient(url, Duration.ofSeconds(5), mapper, Duration.ZERO, () -> TOKEN).available())
                .isFalse();
    }

    @Test
    void theTokenFileIsGeneratedOnceReadableByTheRunnerAndThenReused(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("runner").resolve("token");
        String first = PythonRunConfig.tokenSupplier("", file.toString()).get();
        assertThat(first).hasSizeGreaterThanOrEqualTo(PythonRunConfig.MIN_TOKEN_LENGTH);
        assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(file))).isEqualTo("rw-r--r--");
        assertThat(PythonRunConfig.tokenSupplier(null, file.toString()).get()).isEqualTo(first);
        assertThat(PythonRunConfig.tokenSupplier(TOKEN, file.toString()).get()).isEqualTo(TOKEN);
        assertThat(PythonRunConfig.tokenSupplier("", "").get()).isNull();
        assertThatThrownBy(() -> PythonRunConfig.tokenSupplier("short", null))
                .isInstanceOf(IllegalArgumentException.class);
        Path tooShort = dir.resolve("short");
        Files.writeString(tooShort, "abc");
        assertThatThrownBy(() -> PythonRunConfig.tokenSupplier(null, tooShort.toString()))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
