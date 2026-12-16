package com.learnai.exercise;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * Story #250 : client HTTP du service d'exécution contre un vrai serveur HTTP (JDK) : code transmis en UTF-8,
 * réponse 200 lue, 503 BUSY, réponse illisible, service arrêté et délai client dépassé => RUNNER_UNAVAILABLE.
 */
class HttpPythonRunClientTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private HttpServer server;

    private String serve(int status, String body, long delayMs, AtomicReference<String> received) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/runs", exchange -> {
            if (received != null) {
                received.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            }
            try {
                Thread.sleep(delayMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/";
    }

    @AfterEach
    void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void theCodeIsSentInUtf8AndTheOutcomeIsRead() throws Exception {
        AtomicReference<String> received = new AtomicReference<>();
        String url = serve(200, "{\"status\":\"RUNTIME_ERROR\",\"exitCode\":1,\"stdout\":\"café 🎉\\n\","
                + "\"stderr\":\"ValueError: é\\n\",\"stdoutTruncated\":true,\"stderrTruncated\":false,"
                + "\"durationMs\":42}", 0, received);
        PythonRunOutcome outcome = new HttpPythonRunClient(url, Duration.ofSeconds(5), mapper).run("print('café 🎉')");
        assertThat(mapper.readTree(received.get()).path("code").asText()).isEqualTo("print('café 🎉')");
        assertThat(outcome).isEqualTo(new PythonRunOutcome("RUNTIME_ERROR", 1, "café 🎉\n", "ValueError: é\n", true,
                false, 42));
    }

    @Test
    void aBusyRunnerIsBusyAndAnyOtherFailureIsUnavailable() throws Exception {
        String url = serve(503, "{\"status\":\"RUNNER_BUSY\"}", 0, null);
        assertThat(new HttpPythonRunClient(url, Duration.ofSeconds(5), mapper).run("x").status())
                .isEqualTo("RUNNER_BUSY");
        stop();
        url = serve(503, "{\"status\":\"RUNNER_UNAVAILABLE\"}", 0, null);
        assertThat(new HttpPythonRunClient(url, Duration.ofSeconds(5), mapper).run("x").status())
                .isEqualTo("RUNNER_UNAVAILABLE");
        stop();
        url = serve(200, "<html>proxy error</html>", 0, null);
        assertThat(new HttpPythonRunClient(url, Duration.ofSeconds(5), mapper).run("x").status())
                .isEqualTo("RUNNER_UNAVAILABLE");
        stop();
        server = null;
        // service arrêté (port fermé)
        assertThat(new HttpPythonRunClient(url, Duration.ofSeconds(2), mapper).run("x").status())
                .isEqualTo("RUNNER_UNAVAILABLE");
    }

    @Test
    void theClientTimeoutGivesUnavailableInsteadOfWaitingForever() throws Exception {
        String url = serve(200, "{\"status\":\"OK\"}", 1500, null);
        long started = System.nanoTime();
        PythonRunOutcome outcome = new HttpPythonRunClient(url, Duration.ofMillis(300), mapper).run("x");
        assertThat(outcome.status()).isEqualTo("RUNNER_UNAVAILABLE");
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofMillis(1400));
    }
}
