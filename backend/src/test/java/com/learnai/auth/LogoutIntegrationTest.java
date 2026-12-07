package com.learnai.auth;

import com.learnai.support.Accounts;
import com.learnai.support.RecordingMailer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.support.InMemoryMongo;
import com.learnai.support.Sessions;
import com.learnai.user.UserRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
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

/** La déconnexion invalide la session côté serveur : le jeton ne donne plus accès aux pages protégées. */
@SpringBootTest
@AutoConfigureMockMvc
class LogoutIntegrationTest {

    private static final String TEST_KEY = "test-only-signing-key-logout-0123456789";

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        InMemoryMongo.register(registry);
        registry.add("app.jwt.secret", () -> TEST_KEY);
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private RecordingMailer mailer;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private LoginAttemptRepository attempts;

    @Autowired
    private RevokedSessionRepository revoked;

    @Autowired
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() throws Exception {
        userRepository.deleteAll();
        attempts.deleteAll();
        revoked.deleteAll();
        Accounts.register(mvc, mailer, "ada@example.com", "secret123456");
    }

    private String login() throws Exception {
        MvcResult result = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest("ada@example.com", "secret123456"))))
                .andExpect(status().isOk()).andReturn();
        return Sessions.token(result);
    }

    @Test
    void logoutRevokesTheSessionAndClearsTheCookie() throws Exception {
        String token = login();
        mvc.perform(get("/api/roadmap").cookie(Sessions.cookie(token))).andExpect(status().isOk())
                // Pages protégées jamais mises en cache par le navigateur (retour arrière après déconnexion).
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")));

        MvcResult logout = mvc.perform(post("/api/auth/logout").cookie(Sessions.cookie(token)))
                .andExpect(status().isNoContent()).andReturn();
        assertThat(logout.getResponse().getHeader("Set-Cookie"))
                .startsWith(SessionCookies.NAME + "=;").contains("Max-Age=0").contains("HttpOnly");
        // Story #122 : + nouveau jeton CSRF anonyme (la connexion suivante n'est plus refusée une fois).
        assertThat(logout.getResponse().getHeaders("Set-Cookie")).hasSize(2)
                .anySatisfy(cookie -> assertThat(cookie).startsWith("XSRF-TOKEN=").doesNotContain("Max-Age=0"));

        // Le jeton, même rejoué (copie, cache, retour arrière), ne donne plus accès à rien.
        for (String path : new String[] {"/api/auth/me", "/api/roadmap", "/api/placement/questionnaire"}) {
            mvc.perform(get(path).cookie(Sessions.cookie(token))).andExpect(status().isUnauthorized());
        }
    }

    @Test
    void logoutAlsoRevokesTokensRenewedForTheSameSession() throws Exception {
        String userId = userRepository.findByEmail("ada@example.com").orElseThrow().getId();
        JwtService past = new JwtService(TEST_KEY, Duration.ofDays(7), Duration.ofHours(1),
                Clock.fixed(Instant.now().minus(Duration.ofDays(2)), ZoneOffset.UTC));
        String old = past.issue(userId, "ada@example.com", "session-1").token();
        String renewed = Sessions.token(mvc.perform(get("/api/auth/me").cookie(Sessions.cookie(old)))
                .andExpect(status().isOk()).andReturn());
        assertThat(renewed).isNotNull().isNotEqualTo(old);

        mvc.perform(post("/api/auth/logout").cookie(Sessions.cookie(old))).andExpect(status().isNoContent());

        mvc.perform(get("/api/auth/me").cookie(Sessions.cookie(renewed))).andExpect(status().isUnauthorized());
    }

    @Test
    void logoutOnlyClosesTheCurrentSession() throws Exception {
        String laptop = login();
        String phone = login();

        mvc.perform(post("/api/auth/logout").cookie(Sessions.cookie(laptop))).andExpect(status().isNoContent());

        mvc.perform(get("/api/auth/me").cookie(Sessions.cookie(laptop))).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/me").cookie(Sessions.cookie(phone))).andExpect(status().isOk());
    }

    @Test
    void logoutEverywhereRevokesEverySessionIncludingAStolenToken() throws Exception {
        String laptop = login();
        String stolen = login();
        String userId = userRepository.findByEmail("ada@example.com").orElseThrow().getId();
        // Jeton volé renouvelé par l'attaquant : même session, toujours refusé après la révocation globale.
        JwtService past = new JwtService(TEST_KEY, Duration.ofDays(7), Duration.ofHours(1),
                Clock.fixed(Instant.now().minus(Duration.ofDays(2)), ZoneOffset.UTC));
        String oldStolen = past.issue(userId, "ada@example.com", "stolen-session").token();
        String renewedStolen = Sessions.token(mvc.perform(get("/api/auth/me").cookie(Sessions.cookie(oldStolen)))
                .andExpect(status().isOk()).andReturn());

        MvcResult result = mvc.perform(post("/api/auth/logout-all").cookie(Sessions.cookie(laptop)))
                .andExpect(status().isNoContent()).andReturn();
        assertThat(result.getResponse().getHeaders("Set-Cookie")).hasSize(2)
                .anySatisfy(cookie -> assertThat(cookie).startsWith("XSRF-TOKEN="));
        assertThat(result.getResponse().getHeader("Set-Cookie")).startsWith(SessionCookies.NAME + "=;")
                .contains("Max-Age=0");

        for (String token : new String[] {laptop, stolen, oldStolen, renewedStolen}) {
            mvc.perform(get("/api/auth/me").cookie(Sessions.cookie(token))).andExpect(status().isUnauthorized());
        }
        // Une nouvelle connexion ouvre une session valide.
        mvc.perform(get("/api/roadmap").cookie(Sessions.cookie(login()))).andExpect(status().isOk());
    }

    @Test
    void logoutEverywhereRequiresASessionAndOnlyAffectsItsUser() throws Exception {
        mvc.perform(post("/api/auth/logout-all")).andExpect(status().isUnauthorized());
        String ada = login();
        String bob = Sessions.token(Accounts.register(mvc, mailer, "bob@example.com", "secret123456"));

        mvc.perform(post("/api/auth/logout-all").cookie(Sessions.cookie(bob))).andExpect(status().isNoContent());

        mvc.perform(get("/api/auth/me").cookie(Sessions.cookie(bob))).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/me").cookie(Sessions.cookie(ada))).andExpect(status().isOk());
    }

    @Test
    void logoutWithoutOrWithInvalidSessionStillClearsTheCookie() throws Exception {
        for (MvcResult result : new MvcResult[] {
                mvc.perform(post("/api/auth/logout")).andExpect(status().isNoContent()).andReturn(),
                mvc.perform(post("/api/auth/logout").cookie(Sessions.cookie("garbage")))
                        .andExpect(status().isNoContent()).andReturn()}) {
            assertThat(result.getResponse().getHeader("Set-Cookie")).contains("Max-Age=0");
        }
        assertThat(revoked.count()).isZero();
    }

    @Test
    void cookieIsSecureBehindAnHttpsProxy() throws Exception {
        MvcResult result = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .header("X-Forwarded-Proto", "https")
                        .content(objectMapper.writeValueAsString(new LoginRequest("ada@example.com", "secret123456"))))
                .andExpect(status().isOk()).andReturn();
        assertThat(result.getResponse().getHeader("Set-Cookie")).contains("Secure");
    }
}
