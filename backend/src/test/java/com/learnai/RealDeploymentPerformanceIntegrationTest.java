package com.learnai;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.roadmap.RoadmapSeeder;
import com.learnai.support.PerfRoadmap;
import com.learnai.support.RealMongo;
import com.learnai.user.User;
import com.learnai.user.UserRepository;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.junit.jupiter.api.condition.EnabledIf;

/**
 * Critère « tableau de bord en moins de 2 s avec 100 modules » mesuré sans simulation : vrai serveur HTTP
 * (Tomcat sur un port réel, client {@link HttpClient}, cookies et sérialisation compris) et VRAI MongoDB
 * (Testcontainers), cache de structure vide au départ. Ignoré sans Docker ni serveur externe (LEARNAI_TEST_MONGO) ; exécuté par la CI et par scripts/real-mongo-tests.sh.
 * Le test navigateur correspondant est {@code e2e/tests/dashboard.spec.mjs} (Playwright, pile Docker complète).
 */
@EnabledIf("com.learnai.support.RealMongo#available")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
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

    /** Compte créé directement en base (vérifié) : pas de MockMvc, dont le csrf() altérerait le filtre CSRF réel. */
    @Autowired
    private PasswordEncoder encoder;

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
        seeder.load(PerfRoadmap.withCourses(seeder.readDefault(), MODULES)); // vide aussi le cache de structure
        users.save(new User(EMAIL, encoder.encode(PASSWORD), Instant.now()));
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
        // Jeton CSRF (cookie XSRF-TOKEN + en-tête X-XSRF-TOKEN), comme le front avant sa première requête POST.
        HttpResponse<String> csrf = http.send(HttpRequest.newBuilder(uri("/api/auth/csrf")).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(csrf.statusCode()).isEqualTo(200);
        String csrfToken = objectMapper.readTree(csrf.body()).path("token").asText();
        HttpResponse<String> login = http.send(HttpRequest.newBuilder(uri("/api/auth/login"))
                .header("Content-Type", "application/json")
                .header("Cookie", "XSRF-TOKEN=" + csrfToken)
                .header("X-XSRF-TOKEN", csrfToken)
                .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"email\":\"" + EMAIL + "\",\"password\":\"" + PASSWORD + "\"}"))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertThat(login.statusCode()).isEqualTo(200);
        String cookie = login.headers().allValues("Set-Cookie").stream()
                .filter(c -> c.startsWith("LEARNAI_SESSION=")).findFirst().orElseThrow().split(";", 2)[0];

        HttpResponse<String> roadmap = http.send(HttpRequest.newBuilder(uri("/api/roadmap"))
                .header("Cookie", cookie).GET().build(), HttpResponse.BodyHandlers.ofString());
        Duration elapsed = Duration.ofNanos(System.nanoTime() - start);

        assertThat(roadmap.statusCode()).isEqualTo(200);
        JsonNode body = objectMapper.readTree(roadmap.body());
        assertThat(body.path("progress").path("totalCourses").asInt()).isEqualTo(MODULES);
        assertThat(elapsed).isLessThan(Duration.ofSeconds(2));
    }
}
