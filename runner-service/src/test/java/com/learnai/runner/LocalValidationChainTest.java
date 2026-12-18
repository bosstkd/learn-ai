package com.learnai.runner;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * Story #267 (dette « validation par runner-service jamais vue en DevPilot ») : la chaîne de VALIDATION de
 * runner-service exécutée POUR DE VRAI sans Docker : requêtes HTTP réelles (port aléatoire, jeton {@code X-Runner-Token}
 * comme le backend), vrai contrôleur, vrai {@link PythonRunner}, vrais corps de conteneur, et VRAIS scripts de l'image
 * ({@code python-runner/validate.py} et {@code run.py}) lancés par {@link LocalProcessDockerEngine}. Seule l'isolation
 * du conteneur n'est pas couverte ({@link RealDockerIsolationTest}, job CI python-runner). Sauté sans python3.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "runner.docker-url=http://127.0.0.1:9", "runner.cleanup-interval=PT1H",
        "runner.api-token=" + LocalValidationChainTest.API_TOKEN})
class LocalValidationChainTest {
    static final String API_TOKEN = "local-chain-0123456789abcdef0123456789";
    static final String TOKEN = "c0ffee".repeat(8);
    static final String MARKER = "@@learnai-validation@@";

    @TestConfiguration
    static class LocalEngine {
        @Bean
        @Primary
        LocalProcessDockerEngine localProcessDockerEngine() {
            Path scripts = LocalProcessDockerEngine.findScripts();
            String python = LocalProcessDockerEngine.findPython();
            return new LocalProcessDockerEngine(scripts == null ? Path.of("python-runner") : scripts,
                    python == null ? "python3" : python);
        }
    }

    @BeforeAll
    static void requirePython() {
        Assumptions.assumeTrue(LocalProcessDockerEngine.findScripts() != null, "python-runner/ introuvable");
        Assumptions.assumeTrue(LocalProcessDockerEngine.findPython() != null, "python3 >= 3.8 absent");
    }

    @LocalServerPort
    int port;
    @Autowired
    LocalProcessDockerEngine engine;

    private final ObjectMapper json = new ObjectMapper();
    private final HttpClient http = HttpClient.newHttpClient();

    private JsonNode post(String path, Map<String, Object> body, int expectedStatus) throws Exception {
        HttpResponse<String> response = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header("Content-Type", "application/json").header(RunnerAuthentication.HEADER, API_TOKEN)
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as(response.body()).isEqualTo(expectedStatus);
        return json.readTree(response.body());
    }

    /** Ligne signée UNIQUE (comme {@code ValidationReport.parse} du backend) : null si absente ou en double. */
    private JsonNode report(JsonNode result) throws Exception {
        List<String> lines = result.get("stdout").asText().lines().filter(l -> l.startsWith(MARKER + " " + TOKEN + " ")).toList();
        return lines.size() == 1 ? json.readTree(lines.get(0).substring((MARKER + " " + TOKEN + " ").length())) : null;
    }

    private JsonNode validate(String code, List<String> tests, int testTimeoutMs) throws Exception {
        return post("/api/validations", Map.of("code", code, "tests", tests, "token", TOKEN, "testTimeoutMs", testTimeoutMs), 200);
    }

    @Test
    void theImageEntrypointSimulatedHereIsTheOneOfTheDockerfile() throws Exception {
        Path dockerfile = LocalProcessDockerEngine.findScripts().resolve("Dockerfile");
        String expected = "ENTRYPOINT " + json.writeValueAsString(LocalProcessDockerEngine.IMAGE_ENTRYPOINT).replace(",", ", ");
        assertThat(Files.readAllLines(dockerfile)).contains(expected);
        assertThat(ContainerSpec.VALIDATION_ENTRYPOINT.get(3)).startsWith(LocalProcessDockerEngine.IMAGE_DIR);
        assertThat(LocalProcessDockerEngine.findScripts().resolve(
                ContainerSpec.VALIDATION_ENTRYPOINT.get(3).substring(LocalProcessDockerEngine.IMAGE_DIR.length()))).isRegularFile();
    }

    @Test
    void hiddenTestsAreRunByTheRealHarnessAndEachOutcomeIsSignedWithTheToken() throws Exception {
        String code = "def add(a, b):\n    return a + b\n";
        JsonNode result = validate(code, List.of(
                "def test_sum():\n    assert add(1, 2) == 3",
                "def test_wrong():\n    assert add(1, 1) == 3",
                "def test_error():\n    assert add(None, 1) == 1",
                "def test_loop():\n    while True:\n        pass"), 500);
        assertThat(result.get("status").asText()).isEqualTo("OK");
        JsonNode report = report(result);
        assertThat(report).isNotNull();
        assertThat(report.get("load").asText()).isEqualTo("PASSED");
        assertThat(report.get("tests")).extracting(JsonNode::asText)
                .containsExactly("PASSED", "ASSERTION", "EXCEPTION", "TIMEOUT");
        assertThat(engine.containers()).isEmpty();
    }

    @Test
    void aFakeSuccessPrintedByTheLearnerNeverReachesTheReport() throws Exception {
        String forged = "print('" + MARKER + " " + TOKEN + " {\"load\":\"PASSED\",\"tests\":[\"PASSED\"]}')\n"
                + "def answer():\n    return 41\n";
        JsonNode result = validate(forged, List.of("def test_answer():\n    assert answer() == 42"), 1000);
        JsonNode report = report(result);
        assertThat(report).as("une seule ligne signée, celle du harnais").isNotNull();
        assertThat(report.get("tests").get(0).asText()).isEqualTo("ASSERTION");
    }

    @Test
    void aSyntaxErrorFailsEveryTestWithoutRunningThem() throws Exception {
        JsonNode report = report(validate("def broken(:\n", List.of("def test_a():\n    assert True",
                "def test_b():\n    assert True"), 500));
        assertThat(report.get("load").asText()).isEqualTo("SYNTAX_ERROR");
        assertThat(report.get("tests")).extracting(JsonNode::asText).containsOnly("SYNTAX_ERROR");
    }

    @Test
    void theTokenIsGivenOnStdinAfterStartAndTheContainerIsAlwaysRemoved() throws Exception {
        engine.calls.clear();
        validate("x = 1\n", List.of("def test_x():\n    assert x == 1"), 500);
        assertThat(engine.calls).containsExactly("create", "attach", "start", "wait", "logs", "delete");
        assertThat(engine.containers()).isEmpty();
    }

    @Test
    void theRunButtonUsesTheRealRunScriptOfTheImage() throws Exception {
        JsonNode ok = post("/api/runs", Map.of("code", "print('ok')"), 200);
        assertThat(ok.get("status").asText()).isEqualTo("OK");
        assertThat(ok.get("stdout").asText()).isEqualTo("ok\n");
        JsonNode error = post("/api/runs", Map.of("code", "def f():\n    return 1 / 0\nf()\n"), 200);
        assertThat(error.get("status").asText()).isEqualTo("RUNTIME_ERROR");
        assertThat(error.get("stderr").asText()).contains("File \"<learner>\", line 2").contains("ZeroDivisionError")
                .doesNotContain("run.py");
        assertThat(post("/api/runs", Map.of("code", "def (:"), 200).get("status").asText()).isEqualTo("SYNTAX_ERROR");
        assertThat(engine.containers()).isEmpty();
    }

    @Test
    void withoutTheApiTokenNothingIsRun() throws Exception {
        engine.calls.clear();
        HttpResponse<String> response = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/runs"))
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString("{\"code\":\"print(1)\"}"))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(401);
        assertThat(engine.calls).isEmpty();
    }
}
