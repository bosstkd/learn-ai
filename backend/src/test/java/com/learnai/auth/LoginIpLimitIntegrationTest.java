package com.learnai.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.support.Accounts;
import com.learnai.support.InMemoryMongo;
import com.learnai.support.RecordingMailer;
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

/** Limitation par adresse IP : 6 échecs (tous emails confondus) dans la fenêtre => l'adresse est bloquée 15 min. */
@SpringBootTest(properties = {"app.login.ip-max-failures=6", "app.login.ip-window=PT15M"})
@AutoConfigureMockMvc
class LoginIpLimitIntegrationTest {

    private static final String ATTACKER = "203.0.113.50";
    private static final String NETWORK_LOCKED =
            "Too many failed login attempts from your network, try again in 15 minutes.";

    @DynamicPropertySource
    static void mongoProperties(DynamicPropertyRegistry registry) {
        InMemoryMongo.register(registry);
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private RecordingMailer mailer;

    @Autowired
    private UserRepository users;

    @Autowired
    private LoginAttemptRepository attempts;

    @Autowired
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() throws Exception {
        users.deleteAll();
        attempts.deleteAll();
        Accounts.register(mvc, mailer, "ada@example.com", "secret123456");
    }

    private ResultActions login(String email, String password, String ip) throws Exception {
        return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .with(request -> {
                    request.setRemoteAddr(ip);
                    return request;
                })
                .content(objectMapper.writeValueAsString(new LoginRequest(email, password))));
    }

    @Test
    void sprayingManyAccountsFromOneAddressBlocksThatAddressOnly() throws Exception {
        // Moins de 5 essais par compte (aucun blocage de compte), mais 6 échecs pour l'adresse.
        for (int i = 0; i < 5; i++) {
            login("user" + i + "@example.com", "guess", ATTACKER).andExpect(status().isUnauthorized());
        }
        login("user5@example.com", "guess", ATTACKER)
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "900"))
                .andExpect(jsonPath("$.message").value(NETWORK_LOCKED));

        // Même un bon mot de passe est refusé depuis cette adresse pendant le blocage...
        login("ada@example.com", "secret123456", ATTACKER).andExpect(status().isTooManyRequests())
                .andExpect(header().doesNotExist("Set-Cookie"));
        // ... mais pas depuis une autre adresse.
        login("ada@example.com", "secret123456", "198.51.100.1").andExpect(status().isOk());
    }

    @Test
    void aSuccessfulLoginDoesNotResetTheAddressCounter() throws Exception {
        for (int i = 0; i < 5; i++) {
            login("user" + i + "@example.com", "guess", ATTACKER).andExpect(status().isUnauthorized());
        }
        login("ada@example.com", "secret123456", ATTACKER).andExpect(status().isOk());
        login("user9@example.com", "guess", ATTACKER).andExpect(status().isTooManyRequests());
    }

    @Test
    void theCounterStartsAgainOnceTheWindowIsOver() throws Exception {
        for (int i = 0; i < 5; i++) {
            login("user" + i + "@example.com", "guess", ATTACKER).andExpect(status().isUnauthorized());
        }
        // Fenêtre écoulée (on la vieillit en base) : les échecs précédents ne comptent plus.
        String key = LoginAttemptService.ipKey(ATTACKER);
        LoginAttempt counter = attempts.findById(key).orElseThrow();
        assertThat(counter.getFailures()).isEqualTo(5);
        attempts.save(new LoginAttempt(key, null, counter.getFailures(), null, Instant.now().minusSeconds(1)));

        login("user5@example.com", "guess", ATTACKER).andExpect(status().isUnauthorized());
        assertThat(attempts.findById(key).orElseThrow().getFailures()).isEqualTo(1);
    }
}
