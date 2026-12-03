package com.learnai.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.support.InMemoryMongo;
import com.learnai.user.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Dette « preuve de travail adaptative » : la hausse forte vise l'adresse qui inscrit en série (+1 bit par
 * inscription à partir de la 2e, au plus 3 bits ici) ; les autres visiteurs gardent la difficulté de base, et un
 * défi obtenu depuis une autre adresse ne permet pas d'y échapper.
 */
@SpringBootTest(properties = {"app.registration.pow-difficulty=4", "app.registration.pow-adaptive-threshold=0",
        "app.registration.pow-address-threshold=2", "app.registration.pow-address-max-extra-bits=3"})
@AutoConfigureMockMvc
class RegistrationPerAddressProofIntegrationTest {

    private static final String BUSY = "198.51.100.10";
    private static final String QUIET = "198.51.100.20";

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
    private MongoTemplate mongo;

    private int registered;

    @BeforeEach
    @AfterEach
    void cleanUp() {
        users.deleteAll();
        mongo.dropCollection("registration_volume");
        mongo.dropCollection("registration_attempts");
    }

    private JsonNode challenge(String ip) throws Exception {
        return json.readTree(mvc.perform(get("/api/auth/register-challenge").with(request -> {
            request.setRemoteAddr(ip);
            return request;
        })).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private ResultActions register(String ip, String challenge, int bits) throws Exception {
        RegistrationProof proof = new RegistrationProof(challenge,
                RegistrationProofIntegrationTest.solve(challenge, bits));
        return mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .with(request -> {
                    request.setRemoteAddr(ip);
                    return request;
                })
                .content(json.writeValueAsString(new RegisterRequest("user" + (registered++) + "@example.com",
                        "secret123456", proof))));
    }

    private int registerFrom(String ip) throws Exception {
        JsonNode c = challenge(ip);
        int difficulty = c.get("difficulty").asInt();
        register(ip, c.get("challenge").asText(), difficulty).andExpect(status().isCreated());
        return difficulty;
    }

    @Test
    void theAddressThatRegistersInSeriesPaysDoubleForEachAccountWhileOthersPayTheBase() throws Exception {
        assertThat(registerFrom(BUSY)).isEqualTo(4);
        assertThat(registerFrom(BUSY)).isEqualTo(4);
        assertThat(registerFrom(BUSY)).isEqualTo(5);
        assertThat(registerFrom(BUSY)).isEqualTo(6);
        assertThat(registerFrom(BUSY)).isEqualTo(7);
        assertThat(challenge(BUSY).get("difficulty").asInt()).isEqualTo(7); // plafond : 3 bits
        // Un autre visiteur n'est pas ralenti par la série.
        assertThat(challenge(QUIET).get("difficulty").asInt()).isEqualTo(4);
    }

    @Test
    void aChallengeObtainedFromAnotherAddressDoesNotEscapeTheHigherDifficulty() throws Exception {
        for (int i = 0; i < 4; i++) {
            registerFrom(BUSY);
        }
        String easy = challenge(QUIET).get("challenge").asText(); // 4 bits
        register(BUSY, easy, 4)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(InvalidRegistrationProofException.MESSAGE));
        register(QUIET, easy, 4).andExpect(status().isCreated());
    }
}
