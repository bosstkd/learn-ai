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
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** Dette « aucune limitation de débit sur l'inscription » : 3 tentatives par IP et par heure ici. */
@SpringBootTest(properties = {"app.registration.max-attempts=3", "app.registration.window=PT1H"})
@AutoConfigureMockMvc
class RegistrationRateLimitIntegrationTest {

    private static final String PASSWORD = "secret123456";

    @DynamicPropertySource
    static void mongoProperties(DynamicPropertyRegistry registry) {
        InMemoryMongo.register(registry);
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository users;

    @Autowired
    private MongoTemplate mongo;

    @BeforeEach
    void cleanUp() {
        users.deleteAll();
        mongo.remove(new Query(), RegistrationAttempt.class);
    }

    private ResultActions register(String ip, String email) throws Exception {
        return mvc.perform(post("/api/auth/register")
                .with(request -> {
                    request.setRemoteAddr(ip);
                    return request;
                })
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(new RegisterRequest(email, PASSWORD))));
    }

    private ResultActions resend(String ip, String email) throws Exception {
        return mvc.perform(post("/api/auth/resend-verification")
                .with(request -> {
                    request.setRemoteAddr(ip);
                    return request;
                })
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(new ResendVerificationRequest(email))));
    }

    @Test
    void resendRequestsAreLimitedPerAddressWhateverTheEmail() throws Exception {
        // Adresses inexistantes ou différentes à chaque fois : le délai par compte ne protège pas, la limite par IP oui.
        resend("203.0.113.7", "x1@example.com").andExpect(status().isAccepted());
        resend("203.0.113.7", "x2@example.com").andExpect(status().isAccepted());
        resend("203.0.113.7", "x3@example.com").andExpect(status().isAccepted());

        resend("203.0.113.7", "x4@example.com")
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"));
        resend("203.0.113.8", "x4@example.com").andExpect(status().isAccepted());
    }

    @Test
    void registrationAndResendShareTheSameBudgetPerAddress() throws Exception {
        register("203.0.113.9", "b1@example.com").andExpect(status().isCreated());
        resend("203.0.113.9", "b1@example.com").andExpect(status().isAccepted());
        resend("203.0.113.9", "b1@example.com").andExpect(status().isAccepted());

        register("203.0.113.9", "b2@example.com").andExpect(status().isTooManyRequests());
        resend("203.0.113.9", "b1@example.com").andExpect(status().isTooManyRequests());
        assertThat(users.findByEmail("b2@example.com")).isEmpty();
    }

    @Test
    void fourthAttemptFromTheSameAddressIsRejectedWith429AndNoAccountIsCreated() throws Exception {
        register("203.0.113.1", "a1@example.com").andExpect(status().isCreated());
        register("203.0.113.1", "a2@example.com").andExpect(status().isCreated());
        register("203.0.113.1", "a3@example.com").andExpect(status().isCreated());

        register("203.0.113.1", "a4@example.com")
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "3600"))
                .andExpect(jsonPath("$.message").value(RegistrationRateLimitedException.message(
                        java.time.Duration.ofHours(1))));
        assertThat(users.findByEmail("a4@example.com")).isEmpty();
    }

    @Test
    void probingExistingEmailsCountsAgainstTheLimit() throws Exception {
        register("203.0.113.2", "taken@example.com").andExpect(status().isCreated());
        register("203.0.113.2", "taken@example.com").andExpect(status().isCreated());
        register("203.0.113.2", "taken@example.com").andExpect(status().isCreated());

        // Les inscriptions avec un email existant comptent aussi (elles déclenchent un email au titulaire).
        register("203.0.113.2", "taken@example.com").andExpect(status().isTooManyRequests());
    }

    @Test
    void limitIsPerClientAddressIncludingBehindTheProxy() throws Exception {
        for (int i = 0; i < 3; i++) {
            register("203.0.113.3", "b" + i + "@example.com").andExpect(status().isCreated());
        }
        register("203.0.113.3", "b3@example.com").andExpect(status().isTooManyRequests());

        register("203.0.113.4", "c0@example.com").andExpect(status().isCreated());
        // Derrière Nginx, l'adresse cliente vient de X-Forwarded-For (positionné par le relais).
        mvc.perform(post("/api/auth/register")
                        .with(request -> {
                            request.setRemoteAddr("203.0.113.3");
                            return request;
                        })
                        .header("X-Forwarded-For", "198.51.100.7")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RegisterRequest("d0@example.com", PASSWORD))))
                .andExpect(status().isCreated());
    }

    @Test
    void counterStartsAgainOnceTheWindowIsOver() throws Exception {
        for (int i = 0; i < 3; i++) {
            register("203.0.113.5", "e" + i + "@example.com").andExpect(status().isCreated());
        }
        register("203.0.113.5", "e3@example.com").andExpect(status().isTooManyRequests());

        // Une heure plus tard (fenêtre vieillie en base ; l'index TTL ne l'a pas encore supprimée).
        mongo.updateFirst(Query.query(Criteria.where("_id").is("203.0.113.5")),
                new Update().set("expiresAt", Instant.now().minusSeconds(1)), RegistrationAttempt.class);

        register("203.0.113.5", "e3@example.com").andExpect(status().isCreated());
    }
}
