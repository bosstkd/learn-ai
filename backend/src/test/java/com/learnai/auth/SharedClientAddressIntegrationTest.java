package com.learnai.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.support.Accounts;
import com.learnai.support.InMemoryMongo;
import com.learnai.support.RecordingMailer;
import com.learnai.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Dette « IP réelle dépendante du proxy amont » : quand Nginx signale une adresse partagée (proxy de confiance sans
 * X-Forwarded-For), les visiteurs ne sont plus bloqués ensemble : limite d'inscription distincte et plus haute,
 * pas de blocage de l'adresse à la connexion (les blocages par compte restent).
 */
@SpringBootTest(properties = {"app.registration.max-attempts=3", "app.registration.shared-max-attempts=6",
        "app.login.ip-max-failures=3", "app.client.trust-shared-address-header=true"})
@AutoConfigureMockMvc
class SharedClientAddressIntegrationTest {

    private static final String PROXY = "10.1.2.3";

    @DynamicPropertySource
    static void mongoProperties(DynamicPropertyRegistry registry) {
        InMemoryMongo.register(registry);
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper json;

    @Autowired
    private UserRepository users;

    @Autowired
    private RecordingMailer mailer;

    @Autowired
    private LoginAttemptRepository attempts;

    @Autowired
    private MongoTemplate mongo;

    @BeforeEach
    void cleanUp() {
        users.deleteAll();
        attempts.deleteAll();
        mongo.remove(new Query(), RegistrationAttempt.class);
    }

    private ResultActions register(String email, boolean shared) throws Exception {
        return mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .with(request -> {
                    request.setRemoteAddr(PROXY);
                    if (shared) {
                        request.addHeader(ClientAddresses.SHARED_HEADER, "1");
                    }
                    return request;
                })
                .content(json.writeValueAsString(new RegisterRequest(email, "secret123456"))));
    }

    private ResultActions login(String email, boolean shared) throws Exception {
        return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .with(request -> {
                    request.setRemoteAddr(PROXY);
                    if (shared) {
                        request.addHeader(ClientAddresses.SHARED_HEADER, "1");
                    }
                    return request;
                })
                .content(json.writeValueAsString(new LoginRequest(email, "wrong-guess-123"))));
    }

    @Test
    void visitorsBehindAProxyWithoutForwardedForHaveTheirOwnHigherRegistrationLimit() throws Exception {
        for (int i = 0; i < 6; i++) {
            register("visitor" + i + "@example.com", true).andExpect(status().isCreated());
        }
        register("visitor6@example.com", true).andExpect(status().isTooManyRequests());

        // Même adresse, sans signalement : compteur et limite ordinaires (3), indépendants.
        for (int i = 0; i < 3; i++) {
            register("direct" + i + "@example.com", false).andExpect(status().isCreated());
        }
        register("direct3@example.com", false).andExpect(status().isTooManyRequests());
    }

    @Test
    void aSharedAddressIsNeverLockedAsAWholeAtLogin() throws Exception {
        Accounts.register(mvc, mailer, "ada@example.com", "secret123456");
        for (int i = 0; i < 5; i++) {
            login("user" + i + "@example.com", true).andExpect(status().isUnauthorized());
        }
        assertThat(attempts.findById(LoginAttemptService.ipKey(PROXY))).isEmpty();

        // Sans signalement, la même adresse est bloquée après 3 échecs.
        for (int i = 0; i < 2; i++) {
            login("other" + i + "@example.com", false).andExpect(status().isUnauthorized());
        }
        login("other2@example.com", false).andExpect(status().isTooManyRequests());
    }
}
