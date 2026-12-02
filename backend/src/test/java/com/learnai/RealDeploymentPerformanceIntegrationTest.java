package com.learnai;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.roadmap.RoadmapSeeder;
import com.learnai.support.Accounts;
import com.learnai.support.PerfRoadmap;
import com.learnai.support.RealMongo;
import com.learnai.support.RecordingMailer;
import com.learnai.user.UserRepository;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Critère « tableau de bord en moins de 2 s avec 100 modules » mesuré sans simulation : vrai serveur HTTP
 * (Tomcat sur un port réel, client {@link HttpClient}, cookies et sérialisation compris) et VRAI MongoDB
 * (Testcontainers), cache de structure vide au départ. Ignoré sans Docker ; exécuté par la CI.
 * Le test navigateur correspondant est {@code e2e/tests/dashboard.spec.mjs} (Playwright, pile Docker complète).
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
class RealDeploymentPerformanceIntegrationTest {

    static final int MODULES = 100;
    private static final String EMAIL = "perf@example.com";
    private static final String PASSWORD = "secret123456";

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        RealMongo.register(registry);
    }

    @LocalServerPort
    private int port;

    @Autowired
    private MockMvc mvc;

    @Autowired
    private RecordingMailer mailer;

    @Autowired
    private UserRepository users;

    @Autowired
    private RoadmapSeeder seeder;

    @Autowired
    private ObjectMapper objectMapper;

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    @BeforeEach
    void seedHundredModules() throws Exception {
        users.deleteAll();
        mailer.clear();
        seeder.load(PerfRoadmap.withCourses(seeder.readDefault(), MODULES)); // vide aussi le cache de structure
        Accounts.register(mvc, mailer, EMAIL, PASSWORD);
    }

    @AfterEach
    void restore() throws Exception {
        seeder.load(seeder.readDefault());
        users.deleteAll();
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    @Test
    void loginThenDashboardWithHundredModulesTakesLessThanTwoSecondsOnRealMongo() throws Exception {
        long start = System.nanoTime();
        HttpResponse<String> login = http.send(HttpRequest.newBuilder(uri("/api/auth/login"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"email\":\"" + EMAIL + "\",\"password\":\"" + PASSWORD + "\"}"))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertThat(login.statusCode()).isEqualTo(200);
        String cookie = login.headers().firstValue("Set-Cookie").orElseThrow().split(";", 2)[0];

        HttpResponse<String> roadmap = http.send(HttpRequest.newBuilder(uri("/api/roadmap"))
                .header("Cookie", cookie).GET().build(), HttpResponse.BodyHandlers.ofString());
        Duration elapsed = Duration.ofNanos(System.nanoTime() - start);

        assertThat(roadmap.statusCode()).isEqualTo(200);
        JsonNode body = objectMapper.readTree(roadmap.body());
        assertThat(body.path("progress").path("totalCourses").asInt()).isEqualTo(MODULES);
        assertThat(elapsed).isLessThan(Duration.ofSeconds(2));
    }
}
