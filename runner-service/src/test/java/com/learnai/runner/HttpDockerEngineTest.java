package com.learnai.runner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Client HTTP de l'API Docker contre un faux moteur (comme le proxy : HTTP/1.0, connexion fermée). */
class HttpDockerEngineTest {
    private HttpServer server;
    private final List<String> requests = new CopyOnWriteArrayList<>();
    private volatile String lastBody = "";
    private HttpDockerEngine engine;
    private final String name = "learnai-run-00000000-0000-0000-0000-000000000001";

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newCachedThreadPool());
        server.createContext("/", this::handle);
        server.start();
        engine = new HttpDockerEngine(RunnerProperties.defaults("http://127.0.0.1:" + server.getAddress().getPort()),
                new ObjectMapper());
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().toString();
        requests.add(exchange.getRequestMethod() + " " + path);
        lastBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        if (path.equals("/healthz")) {
            reply(exchange, 200, "{\"status\":\"UP\",\"upstream\":true}".getBytes());
        } else if (path.contains("/containers/create")) {
            reply(exchange, path.contains("conflict") ? 409 : 201, "{\"Id\":\"abc\"}".getBytes());
        } else if (path.endsWith("/start")) {
            reply(exchange, 204, null);
        } else if (path.contains("/wait")) {
            // en-têtes tout de suite, code de sortie plus tard (comme le moteur Docker)
            exchange.sendResponseHeaders(200, 0);
            try (OutputStream out = exchange.getResponseBody()) {
                out.flush();
                if (path.contains("slow")) {
                    Thread.sleep(3000);
                }
                out.write("{\"StatusCode\":3}".getBytes());
            } catch (InterruptedException | IOException ignored) {
                // client parti
            }
        } else if (path.contains("/logs")) {
            byte[] data = DockerLogsTest.frames(DockerLogsTest.frame(1, "ok\n".getBytes()),
                    DockerLogsTest.frame(2, "warn\n".getBytes()));
            reply(exchange, 200, data);
        } else if (exchange.getRequestMethod().equals("DELETE")) {
            reply(exchange, path.contains("missing") ? 404 : 204, null);
        } else {
            reply(exchange, 403, "{\"message\":\"Blocked by the docker proxy\"}".getBytes());
        }
    }

    private static void reply(HttpExchange exchange, int status, byte[] body) throws IOException {
        exchange.sendResponseHeaders(status, body == null ? -1 : body.length);
        if (body != null) {
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        }
        exchange.close();
    }

    @Test
    void theFiveOperationsUseTheVersionedDockerApiByName() {
        engine.create(name, Map.of("Image", "learnai-python-runner:1.4.0"));
        assertThat(lastBody).contains("learnai-python-runner:1.4.0");
        engine.start(name);
        assertThat(engine.await(name, Duration.ofSeconds(5))).isEqualTo(OptionalInt.of(3));
        DockerLogs.Captured logs = engine.logs(name, 65536);
        assertThat(logs.stdout()).isEqualTo("ok\n");
        assertThat(logs.stderr()).isEqualTo("warn\n");
        assertThat(engine.remove(name)).isTrue();
        assertThat(requests).containsExactly(
                "POST /v1.41/containers/create?name=" + name,
                "POST /v1.41/containers/" + name + "/start",
                "POST /v1.41/containers/" + name + "/wait?condition=not-running",
                "GET /v1.41/containers/" + name + "/logs?stdout=1&stderr=1",
                "DELETE /v1.41/containers/" + name + "?force=1&v=1");
    }

    @Test
    void waitGivesUpAtTheTimeoutEvenThoughHeadersArrivedAtOnce() {
        long before = System.nanoTime();
        assertThat(engine.await("slow-" + name, Duration.ofMillis(500))).isEmpty();
        assertThat((System.nanoTime() - before) / 1_000_000).isLessThan(2500);
    }

    @Test
    void aMissingContainerIsNotAnErrorButARefusalIs() {
        assertThat(engine.remove("missing-" + name)).isFalse();
        assertThatThrownBy(() -> engine.create("conflict-" + name, Map.of())).isInstanceOf(DockerEngineException.class)
                .hasMessageContaining("409");
    }

    @Test
    void healthNeedsTheProxyAndTheEngineBehindIt() {
        assertThat(engine.available()).isTrue();
        server.stop(0);
        assertThat(engine.available()).isFalse();
        assertThatThrownBy(() -> engine.start(name)).isInstanceOf(DockerEngineException.class);
    }

    @Test
    void storyTwoFiftyOneStdinIsWrittenOnARawAttachedConnection() throws Exception {
        try (java.net.ServerSocket fake = new java.net.ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress())) {
            java.util.concurrent.CompletableFuture<String[]> seen = java.util.concurrent.CompletableFuture.supplyAsync(() -> {
                try (java.net.Socket client = fake.accept()) {
                    String head = HttpDockerEngine.readHead(client.getInputStream());
                    client.getOutputStream().write(("HTTP/1.1 101 UPGRADED\r\nConnection: Upgrade\r\n"
                            + "Upgrade: tcp\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                    client.getOutputStream().flush();
                    String stdin = new String(client.getInputStream().readAllBytes(), StandardCharsets.US_ASCII);
                    return new String[] {head, stdin};
                } catch (IOException e) {
                    throw new java.io.UncheckedIOException(e);
                }
            });
            HttpDockerEngine attached = new HttpDockerEngine(
                    RunnerProperties.defaults("http://127.0.0.1:" + fake.getLocalPort()), new ObjectMapper());
            try (DockerEngine.StdinStream stdin = attached.attachStdin(name)) {
                stdin.send("cafe1234\n".getBytes(StandardCharsets.US_ASCII));
            }
            String[] result = seen.get(5, java.util.concurrent.TimeUnit.SECONDS);
            assertThat(result[0]).startsWith("POST /v1.41/containers/" + name + "/attach?stream=1&stdin=1 HTTP/1.1\r\n")
                    .contains("Upgrade: tcp");
            assertThat(result[1]).isEqualTo("cafe1234\n");
        }
    }

    @Test
    void storyTwoFiftyOneARefusedAttachIsAnEngineError() {
        assertThatThrownBy(() -> engine.attachStdin(name)).isInstanceOf(DockerEngineException.class)
                .hasMessageContaining("403");
    }
}
