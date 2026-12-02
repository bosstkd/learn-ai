package com.learnai.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.support.Accounts;
import com.learnai.support.InMemoryMongo;
import com.learnai.support.RecordingMailer;
import com.learnai.support.Sessions;
import com.learnai.user.User;
import com.learnai.user.UserRepository;
import java.time.Instant;
import java.util.Map;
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
import org.springframework.test.web.servlet.ResultActions;

/**
 * Mot de passe oublié : lien par email (usage unique, durée limitée), aucune énumération des comptes, sessions
 * fermées et nouvelle session ouverte après la réinitialisation.
 */
@SpringBootTest
@AutoConfigureMockMvc
class PasswordResetIntegrationTest {

    private static final String EMAIL = "reset@example.com";
    private static final String OLD = "old-password-123";
    private static final String NEW = "brand-new-password-456";

    @DynamicPropertySource
    static void mongoProperties(DynamicPropertyRegistry registry) {
        InMemoryMongo.register(registry);
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper json;

    @Autowired
    private RecordingMailer mailer;

    @Autowired
    private UserRepository users;

    @Autowired
    private LoginAttemptRepository attempts;

    @Autowired
    private SessionService sessions;

    @Autowired
    private RevokedSessionRepository revoked;

    private String session;

    @BeforeEach
    void setUp() throws Exception {
        users.deleteAll();
        attempts.deleteAll();
        revoked.deleteAll();
        sessions.clearCache();
        mailer.clear();
        session = Sessions.token(Accounts.register(mvc, mailer, EMAIL, OLD));
    }

    private ResultActions forgot(String email) throws Exception {
        return mvc.perform(post("/api/auth/forgot-password").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", email))));
    }

    private ResultActions reset(String token, String password) throws Exception {
        return mvc.perform(post("/api/auth/reset-password").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("token", token, "newPassword", password))));
    }

    private ResultActions login(String password) throws Exception {
        return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", EMAIL, "password", password))));
    }

    private String lastResetToken() {
        var links = mailer.passwordResets(EMAIL);
        assertThat(links).isNotEmpty();
        return links.get(links.size() - 1).token();
    }

    @Test
    void aResetLinkIsSentOnlyToAnExistingAccountWithTheSameAnswerEitherWay() throws Exception {
        String unknown = forgot("nobody@example.com").andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        String known = forgot("Reset@Example.com").andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();

        assertThat(known).isEqualTo(unknown);
        assertThat(mailer.passwordResets("nobody@example.com")).isEmpty();
        assertThat(mailer.passwordResets(EMAIL)).hasSize(1)
                .allSatisfy(s -> assertThat(s.link()).startsWith("http://localhost/reset-password?token="));
        // Seul le SHA-256 du jeton est stocké.
        User stored = users.findByEmail(EMAIL).orElseThrow();
        assertThat(stored.getPasswordResetTokenHash()).isEqualTo(EmailVerificationService.hash(lastResetToken()))
                .isNotEqualTo(lastResetToken());

        // Délai minimal entre deux liens.
        forgot(EMAIL).andExpect(status().isAccepted());
        assertThat(mailer.passwordResets(EMAIL)).hasSize(1);
    }

    @Test
    void theLinkReplacesThePasswordClosesEverySessionAndCanBeUsedOnce() throws Exception {
        forgot(EMAIL).andExpect(status().isAccepted());
        String token = lastResetToken();

        MvcResult result = reset(token, NEW).andExpect(status().isOk())
                .andExpect(jsonPath("$.user.email").value(EMAIL))
                .andExpect(jsonPath("$.expiresAt").isNotEmpty())
                .andExpect(jsonPath("$.token").doesNotExist())
                .andExpect(cookie().exists(SessionCookies.NAME))
                .andReturn();

        mvc.perform(get("/api/roadmap").cookie(Sessions.cookie(Sessions.token(result)))).andExpect(status().isOk());
        mvc.perform(get("/api/roadmap").cookie(Sessions.cookie(session))).andExpect(status().isUnauthorized());
        login(OLD).andExpect(status().isUnauthorized());
        login(NEW).andExpect(status().isOk());
        User stored = users.findByEmail(EMAIL).orElseThrow();
        assertThat(stored.getPasswordResetTokenHash()).isNull();
        assertThat(stored.getPasswordChangedAt()).isNotNull();

        reset(token, "yet-another-password-789").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("This password reset link is invalid or has expired."))
                .andExpect(jsonPath("$.errors.token").isNotEmpty());
        login(NEW).andExpect(status().isOk());
    }

    @Test
    void anInvalidOrExpiredLinkOrAWeakPasswordIsRefused() throws Exception {
        reset("not-a-real-token", NEW).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.token").isNotEmpty());

        forgot(EMAIL).andExpect(status().isAccepted());
        String token = lastResetToken();
        // Mot de passe non conforme : refusé AVANT de consommer le lien.
        reset(token, "short1").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.newPassword").isNotEmpty());
        assertThat(users.findByEmail(EMAIL).orElseThrow().getPasswordResetTokenHash()).isNotNull();

        User user = users.findByEmail(EMAIL).orElseThrow();
        user.requirePasswordReset(user.getPasswordResetTokenHash(), Instant.now().minusSeconds(7200),
                Instant.now().minusSeconds(1));
        users.save(user);
        reset(token, NEW).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.token").isNotEmpty());
        login(OLD).andExpect(status().isOk());
    }

    @Test
    void anUnverifiedAccountReceivesANewVerificationLinkInstead() throws Exception {
        Accounts.registerUnverified(mvc, "pending@example.com", "pending-password-1");
        User pending = users.findByEmail("pending@example.com").orElseThrow();
        pending.requireVerification(pending.getVerificationTokenHash(), Instant.now().minusSeconds(3600),
                pending.getVerificationExpiresAt());
        users.save(pending);
        int before = mailer.sent("pending@example.com").size();

        forgot("pending@example.com").andExpect(status().isAccepted());

        assertThat(mailer.passwordResets("pending@example.com")).isEmpty();
        assertThat(mailer.sent("pending@example.com")).hasSize(before + 1);
    }

    @Test
    void resettingThePasswordLiftsTheLoginLockOfTheAccount() throws Exception {
        for (int i = 0; i < 5; i++) {
            login("wrong-password-" + i);
        }
        login(OLD).andExpect(status().isTooManyRequests());

        forgot(EMAIL).andExpect(status().isAccepted());
        reset(lastResetToken(), NEW).andExpect(status().isOk());

        login(NEW).andExpect(status().isOk());
    }
}
