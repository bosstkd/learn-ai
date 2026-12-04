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
 * Dette « Preuve de travail contournable par un attaquant bien équipé » : pendant une vague d'inscriptions (toutes
 * IP confondues), la difficulté monte d'un bit par doublement du volume (seuil 3, au plus 2 bits ici).
 */
@SpringBootTest(properties = {"app.registration.pow-difficulty=4", "app.registration.pow-adaptive-threshold=3",
        "app.registration.pow-max-extra-bits=2"})
@AutoConfigureMockMvc
class RegistrationAdaptiveProofIntegrationTest {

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
    }

    private JsonNode challenge() throws Exception {
        return json.readTree(mvc.perform(get("/api/auth/register-challenge")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    private ResultActions register(String challenge, int bits) throws Exception {
        RegistrationProof proof = new RegistrationProof(challenge,
                RegistrationProofIntegrationTest.solve(challenge, bits));
        return mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new RegisterRequest("user" + (registered++) + "@example.com",
                        "secret123456", proof))));
    }

    private int registerWithFreshChallenge() throws Exception {
        JsonNode c = challenge();
        int difficulty = c.get("difficulty").asInt();
        register(c.get("challenge").asText(), difficulty).andExpect(status().isCreated());
        return difficulty;
    }

    @Test
    void theDifficultyRisesWithTheVolumeOfRegistrationsThenIsCapped() throws Exception {
        for (int i = 0; i < 3; i++) {
            assertThat(registerWithFreshChallenge()).isEqualTo(4);
        }
        // 3 inscriptions récentes = seuil : +1 bit ; 6 = deux fois le seuil : +2 bits ; plafond 2 bits.
        for (int i = 0; i < 3; i++) {
            assertThat(registerWithFreshChallenge()).isEqualTo(5);
        }
        for (int i = 0; i < 6; i++) {
            assertThat(registerWithFreshChallenge()).isEqualTo(6);
        }
        assertThat(challenge().get("difficulty").asInt()).isEqualTo(6);
        assertThat(users.count()).isEqualTo(12);
    }

    @Test
    void aChallengeIssuedBeforeTheWaveIsAcceptedWithOneBitLessOnly() throws Exception {
        String early = challenge().get("challenge").asText(); // 4 bits
        String justBefore = null;
        for (int i = 0; i < 6; i++) {
            if (i == 3) {
                justBefore = challenge().get("challenge").asText(); // 5 bits
            }
            registerWithFreshChallenge();
        }
        assertThat(challenge().get("difficulty").asInt()).isEqualTo(6);

        register(early, 4)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(InvalidRegistrationProofException.MESSAGE));
        register(justBefore, 5).andExpect(status().isCreated());
    }
}
