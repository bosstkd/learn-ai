package com.learnai.auth;

import com.learnai.support.Accounts;
import com.learnai.support.RecordingMailer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.support.InMemoryMongo;
import com.learnai.support.Sessions;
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
import org.springframework.test.web.servlet.MvcResult;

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
    private RecordingMailer mailer;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private ObjectMapper objectMapper;

    private String userId;

    @BeforeEach
    void setUp() throws Exception {
        userRepository.deleteAll();
        MvcResult registered = Accounts.register(mvc, mailer, "ada@example.com", "secret123456");
        String body = registered.getResponse().getContentAsString();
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
        mvc.perform(get("/api/auth/me").cookie(Sessions.cookie(tokenIssued(Duration.ofMinutes(5)))))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist("Set-Cookie"))
                .andExpect(header().doesNotExist(SessionCookies.EXPIRES_HEADER));
    }

    @Test
    void activityAfterSixDaysExtendsTheSessionBySevenDays() throws Exception {
        MvcResult result = mvc.perform(get("/api/auth/me")
                        .cookie(Sessions.cookie(tokenIssued(Duration.ofDays(6)))))
                .andExpect(status().isOk())
                .andExpect(header().exists(SessionCookies.EXPIRES_HEADER))
                .andReturn();
        String renewed = Sessions.token(result);
        assertThat(renewed).isNotNull();
        assertThat(result.getResponse().getHeader("Set-Cookie"))
                .contains("HttpOnly").contains("SameSite=Strict").contains("Max-Age=604");

        JsonNode claims = claims(renewed);
        assertThat(claims.get("sub").asText()).isEqualTo(userId);
        assertThat(claims.get("email").asText()).isEqualTo("ada@example.com");
        long expiresIn = claims.get("exp").asLong() - Instant.now().getEpochSecond();
        assertThat(expiresIn).isBetween(7 * 24 * 3600L - 60, 7 * 24 * 3600L);

        mvc.perform(get("/api/roadmap").cookie(Sessions.cookie(renewed)))
                .andExpect(status().isOk());
    }

    @Test
    void sessionExpiresAfterSevenDaysOfInactivity() throws Exception {
        mvc.perform(get("/api/auth/me")
                        .cookie(Sessions.cookie(tokenIssued(Duration.ofDays(7).plusMinutes(1)))))
                .andExpect(status().isUnauthorized())
                .andExpect(header().doesNotExist(SessionCookies.EXPIRES_HEADER));
    }

    /** Jeton émis il y a {@code age} pour une session ouverte il y a {@code sessionAge}. */
    private String tokenOfSession(Duration sessionAge, Duration age, Duration maxSessionAge) {
        Clock past = Clock.fixed(Instant.now().minus(age), ZoneOffset.UTC);
        return new JwtService(TEST_KEY, Duration.ofDays(7), Duration.ofHours(1), maxSessionAge, past)
                .issue(userId, "ada@example.com", "s-" + sessionAge.toHours(), Instant.now().minus(sessionAge))
                .token();
    }

    @Test
    void renewalNeverExtendsTheSessionBeyondThirtyDays() throws Exception {
        // Session ouverte il y a 29 jours, utilisée sans interruption : le renouvellement est plafonné à J+30.
        String token = tokenOfSession(Duration.ofDays(29), Duration.ofDays(6).plusHours(12), Duration.ofDays(30));
        MvcResult result = mvc.perform(get("/api/auth/me").cookie(Sessions.cookie(token)))
                .andExpect(status().isOk())
                .andExpect(header().exists(SessionCookies.EXPIRES_HEADER))
                .andReturn();
        String renewed = Sessions.token(result);
        long expiresIn = claims(renewed).get("exp").asLong() - Instant.now().getEpochSecond();
        assertThat(expiresIn).isBetween(24 * 3600L - 60, 24 * 3600L);
        assertThat(claims(renewed).get("sat").asLong()).isEqualTo(claims(token).get("sat").asLong());
        assertThat(Instant.parse(result.getResponse().getHeader(SessionCookies.EXPIRES_HEADER)))
                .isBefore(Instant.now().plus(Duration.ofDays(1)).plusSeconds(1));

        // Plus rien à repousser : pas de nouveau cookie.
        String atCap = tokenOfSession(Duration.ofDays(29), Duration.ofHours(2), Duration.ofDays(30));
        mvc.perform(get("/api/auth/me").cookie(Sessions.cookie(atCap)))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist("Set-Cookie"));
    }

    @Test
    void sessionOlderThanThirtyDaysRequiresANewLogin() throws Exception {
        // Jeton encore valide d'après son exp (émis avec une limite plus longue) mais session trop ancienne.
        String token = tokenOfSession(Duration.ofDays(31), Duration.ofHours(2), Duration.ofDays(60));
        mvc.perform(get("/api/auth/me").cookie(Sessions.cookie(token)))
                .andExpect(status().isUnauthorized())
                .andExpect(header().doesNotExist(SessionCookies.EXPIRES_HEADER));
        mvc.perform(get("/api/roadmap").cookie(Sessions.cookie(token))).andExpect(status().isUnauthorized());
    }
}
