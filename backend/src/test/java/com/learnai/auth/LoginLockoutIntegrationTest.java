package com.learnai.auth;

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

/** Blocage du compte pendant 15 minutes après 5 échecs de connexion consécutifs. */
@SpringBootTest
@AutoConfigureMockMvc
class LoginLockoutIntegrationTest {

    private static final String EMAIL = "ada@example.com";
    private static final String PASSWORD = "secret123456";
    private static final String LOCKED = "Too many failed login attempts. Your account is locked, try again in 15 minutes.";

    @DynamicPropertySource
    static void mongoProperties(DynamicPropertyRegistry registry) {
        InMemoryMongo.register(registry);
    }

    @Autowired
    private MockMvc mvc;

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
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RegisterRequest(EMAIL, PASSWORD))))
                .andExpect(status().isCreated());
    }

    private ResultActions login(String email, String password) throws Exception {
        return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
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

        LoginAttempt attempt = attempts.findById(EMAIL).orElseThrow();
        assertThat(attempt.getLockedUntil()).isBetween(Instant.now().plusSeconds(14 * 60), Instant.now().plusSeconds(15 * 60));
    }

    @Test
    void accountIsUsableAgainOnceTheLockHasExpired() throws Exception {
        fail(4, EMAIL);
        login(EMAIL, "wrongpass4").andExpect(status().isTooManyRequests());

        // 15 minutes plus tard (on vieillit le blocage en base).
        LoginAttempt locked = attempts.findById(EMAIL).orElseThrow();
        attempts.save(new LoginAttempt(EMAIL, locked.getFailures(), Instant.now().minusSeconds(1), locked.getExpiresAt()));

        login(EMAIL, PASSWORD).andExpect(status().isOk()).andExpect(header().exists("Set-Cookie"));
        assertThat(attempts.findById(EMAIL)).isEmpty();
    }

    @Test
    void failuresAfterAnExpiredLockAreCountedFromZero() throws Exception {
        fail(4, EMAIL);
        login(EMAIL, "wrongpass4").andExpect(status().isTooManyRequests());
        LoginAttempt locked = attempts.findById(EMAIL).orElseThrow();
        attempts.save(new LoginAttempt(EMAIL, locked.getFailures(), Instant.now().minusSeconds(1), locked.getExpiresAt()));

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

        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RegisterRequest("bob@example.com", PASSWORD))))
                .andExpect(status().isCreated());
        login("bob@example.com", PASSWORD).andExpect(status().isOk());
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
