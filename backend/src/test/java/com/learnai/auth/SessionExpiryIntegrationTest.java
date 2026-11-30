package com.learnai.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.config.JwtAuthenticationFilter;
import com.learnai.support.InMemoryMongo;
import com.learnai.user.UserRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/** Session de 7 jours glissants : le jeton est renouvelé à l'usage et n'expire qu'après 7 jours d'inactivité. */
@SpringBootTest
@AutoConfigureMockMvc
class SessionExpiryIntegrationTest {

    /** Clé de test uniquement (aucun secret réel). */
    private static final String TEST_KEY = "test-only-signing-key-0123456789abcdef";

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        InMemoryMongo.register(registry);
        registry.add("app.jwt.secret", () -> TEST_KEY);
        registry.add("app.jwt.ttl", () -> "P7D");
        registry.add("app.jwt.renew-after", () -> "PT1H");
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private ObjectMapper objectMapper;

    private String userId;

    @BeforeEach
    void setUp() throws Exception {
        userRepository.deleteAll();
        String body = mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RegisterRequest("ada@example.com", "secret123456"))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        userId = objectMapper.readTree(body).get("user").get("id").asText();
    }

    /** Jeton émis il y a {@code age}, signé avec la clé de l'application. */
    private String tokenIssued(Duration age) {
        Clock past = Clock.fixed(Instant.now().minus(age), ZoneOffset.UTC);
        return new JwtService(TEST_KEY, Duration.ofDays(7), Duration.ofHours(1), past)
                .generate(userId, "ada@example.com");
    }

    private JsonNode claims(String token) throws Exception {
        return objectMapper.readTree(Base64.getUrlDecoder().decode(token.split("\\.")[1]));
    }

    @Test
    void freshTokenIsNotRenewed() throws Exception {
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + tokenIssued(Duration.ofMinutes(5))))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist(JwtAuthenticationFilter.RENEWED_TOKEN_HEADER));
    }

    @Test
    void activityAfterSixDaysExtendsTheSessionBySevenDays() throws Exception {
        String renewed = mvc.perform(get("/api/auth/me")
                        .header("Authorization", "Bearer " + tokenIssued(Duration.ofDays(6))))
                .andExpect(status().isOk())
                .andExpect(header().exists(JwtAuthenticationFilter.RENEWED_TOKEN_HEADER))
                .andReturn().getResponse().getHeader(JwtAuthenticationFilter.RENEWED_TOKEN_HEADER);

        JsonNode claims = claims(renewed);
        assertThat(claims.get("sub").asText()).isEqualTo(userId);
        assertThat(claims.get("email").asText()).isEqualTo("ada@example.com");
        long expiresIn = claims.get("exp").asLong() - Instant.now().getEpochSecond();
        assertThat(expiresIn).isBetween(7 * 24 * 3600L - 60, 7 * 24 * 3600L);

        mvc.perform(get("/api/roadmap").header("Authorization", "Bearer " + renewed))
                .andExpect(status().isOk());
    }

    @Test
    void sessionExpiresAfterSevenDaysOfInactivity() throws Exception {
        mvc.perform(get("/api/auth/me")
                        .header("Authorization", "Bearer " + tokenIssued(Duration.ofDays(7).plusMinutes(1))))
                .andExpect(status().isUnauthorized())
                .andExpect(header().doesNotExist(JwtAuthenticationFilter.RENEWED_TOKEN_HEADER));
    }
}
