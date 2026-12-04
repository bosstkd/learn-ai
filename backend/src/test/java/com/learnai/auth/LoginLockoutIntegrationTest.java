package com.learnai.auth;

import com.learnai.support.Accounts;
import com.learnai.support.RecordingMailer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.support.InMemoryMongo;
import com.learnai.user.UserRepository;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** Blocage du compte (pour l'adresse IP du client) pendant 15 minutes après 5 échecs de connexion consécutifs. */
@SpringBootTest
@AutoConfigureMockMvc
class LoginLockoutIntegrationTest {

    private static final String EMAIL = "ada@example.com";
    private static final String PASSWORD = "secret123456";
    /** Adresse de MockMvc par défaut. */
    private static final String LOCAL_IP = "127.0.0.1";
    private static final String KEY = LoginAttemptService.accountKey(EMAIL, LOCAL_IP);
    private static final String LOCKED = "Too many failed login attempts. Your account is locked, try again in 15 minutes.";

    @DynamicPropertySource
    static void mongoProperties(DynamicPropertyRegistry registry) {
        InMemoryMongo.register(registry);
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
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() throws Exception {
        userRepository.deleteAll();
        attempts.deleteAll();
        Accounts.register(mvc, mailer, EMAIL, PASSWORD);
    }

    private ResultActions login(String email, String password) throws Exception {
        return login(email, password, LOCAL_IP);
    }

    private ResultActions login(String email, String password, String ip) throws Exception {
        return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .with(request -> {
                    request.setRemoteAddr(ip);
                    return request;
                })
                .content(objectMapper.writeValueAsString(new LoginRequest(email, password))));
    }

    private void fail(int times, String email) throws Exception {
        for (int i = 0; i < times; i++) {
            login(email, "wrongpass" + i).andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.message").value(InvalidCredentialsException.MESSAGE));
        }
    }

    @Test
    void fifthConsecutiveFailureLocksTheAccountFor15Minutes() throws Exception {
        fail(4, EMAIL);

        login(EMAIL, "wrongpass4")
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "900"))
                .andExpect(jsonPath("$.message").value(LOCKED))
                .andExpect(header().doesNotExist("Set-Cookie"));

        // Même le bon mot de passe est refusé pendant le blocage (casse/espaces de l'email ignorés).
        login(" ADA@example.com ", PASSWORD)
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.message").value(LOCKED))
                .andExpect(header().doesNotExist("Set-Cookie"));

        LoginAttempt attempt = attempts.findById(KEY).orElseThrow();
        assertThat(attempt.getLockedUntil()).isBetween(Instant.now().plusSeconds(14 * 60), Instant.now().plusSeconds(15 * 60));
    }

    @Test
    void accountIsUsableAgainOnceTheLockHasExpired() throws Exception {
        fail(4, EMAIL);
        login(EMAIL, "wrongpass4").andExpect(status().isTooManyRequests());

        // 15 minutes plus tard (on vieillit le blocage en base).
        LoginAttempt locked = attempts.findById(KEY).orElseThrow();
        attempts.save(new LoginAttempt(KEY, EMAIL, locked.getFailures(), Instant.now().minusSeconds(1), locked.getExpiresAt()));

        login(EMAIL, PASSWORD).andExpect(status().isOk()).andExpect(header().exists("Set-Cookie"));
        assertThat(attempts.findById(KEY)).isEmpty();
    }

    @Test
    void failuresAfterAnExpiredLockAreCountedFromZero() throws Exception {
        fail(4, EMAIL);
        login(EMAIL, "wrongpass4").andExpect(status().isTooManyRequests());
        LoginAttempt locked = attempts.findById(KEY).orElseThrow();
        attempts.save(new LoginAttempt(KEY, EMAIL, locked.getFailures(), Instant.now().minusSeconds(1), locked.getExpiresAt()));

        fail(4, EMAIL);
        login(EMAIL, "again").andExpect(status().isTooManyRequests());
    }

    @Test
    void successfulLoginResetsTheCounter() throws Exception {
        fail(4, EMAIL);
        login(EMAIL, PASSWORD).andExpect(status().isOk());
        fail(4, EMAIL); // 4 nouveaux échecs : toujours pas de blocage (non consécutifs aux premiers)
        login(EMAIL, PASSWORD).andExpect(status().isOk());
    }

    @Test
    void unknownEmailsAreLockedTheSameWaySoAccountsCannotBeEnumerated() throws Exception {
        fail(4, "nobody@example.com");
        String unknown = login("nobody@example.com", "x1")
                .andExpect(status().isTooManyRequests()).andReturn().getResponse().getContentAsString();

        fail(4, EMAIL);
        String known = login(EMAIL, "x1")
                .andExpect(status().isTooManyRequests()).andReturn().getResponse().getContentAsString();

        assertThat(unknown).isEqualTo(known);
    }

    @Test
    void lockIsPerAccount() throws Exception {
        fail(4, EMAIL);
        login(EMAIL, "x1").andExpect(status().isTooManyRequests());

        Accounts.register(mvc, mailer, "bob@example.com", PASSWORD);
        login("bob@example.com", PASSWORD).andExpect(status().isOk());
    }

    @Test
    void anAttackerCannotLockTheOwnerOutFromAnotherAddress() throws Exception {
        // Quelqu'un qui connaît l'email épuise les essais depuis sa machine...
        for (int i = 0; i < 4; i++) {
            login(EMAIL, "guess" + i, "203.0.113.7").andExpect(status().isUnauthorized());
        }
        login(EMAIL, "guess4", "203.0.113.7").andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.message").value(LOCKED));
        login(EMAIL, PASSWORD, "203.0.113.7").andExpect(status().isTooManyRequests());

        // ... le titulaire, depuis son adresse, n'est pas bloqué et ses échecs sont comptés à part.
        login(EMAIL, PASSWORD, "198.51.100.20").andExpect(status().isOk()).andExpect(header().exists("Set-Cookie"));
        login(EMAIL, "typo", "198.51.100.20").andExpect(status().isUnauthorized());
        // Le blocage de l'attaquant demeure (une réussite ailleurs ne le lève pas).
        login(EMAIL, PASSWORD, "203.0.113.7").andExpect(status().isTooManyRequests());
    }

    @Test
    void verifyingTheEmailLiftsEveryLockOfTheAccount() throws Exception {
        Accounts.registerUnverified(mvc, "eve@example.com", PASSWORD);
        for (int i = 0; i < 5; i++) {
            login("eve@example.com", "guess" + i, "203.0.113.8");
        }
        assertThat(attempts.findById(LoginAttemptService.accountKey("eve@example.com", "203.0.113.8"))).isPresent();

        Accounts.verify(mvc, mailer, "eve@example.com");

        assertThat(attempts.findById(LoginAttemptService.accountKey("eve@example.com", "203.0.113.8"))).isEmpty();
        login("eve@example.com", PASSWORD, "203.0.113.8").andExpect(status().isOk());
    }

    @Test
    void overlongPasswordsCountAsFailures() throws Exception {
        for (int i = 0; i < 4; i++) {
            login(EMAIL, "a1".repeat(50)).andExpect(status().isUnauthorized());
        }
        login(EMAIL, "a1".repeat(50)).andExpect(status().isTooManyRequests());
    }

    @Test
    void lockMessageReportsTheRemainingMinutes() {
        assertThat(AccountLockedException.message(java.time.Duration.ofSeconds(61))).endsWith("in 2 minutes.");
        assertThat(AccountLockedException.message(java.time.Duration.ofSeconds(5))).endsWith("in 1 minute.");
    }
}
