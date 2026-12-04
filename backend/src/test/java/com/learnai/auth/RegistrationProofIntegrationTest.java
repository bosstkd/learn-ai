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

/**
 * Limite d'inscription par IP seulement : l'inscription exige en plus une preuve de travail (défi signé, usage
 * unique), qui rend coûteuse une création de comptes en masse même répartie sur de nombreuses IP.
 */
@SpringBootTest(properties = "app.registration.pow-difficulty=8")
@AutoConfigureMockMvc
class RegistrationProofIntegrationTest {

    private static final String PASSWORD = "secret123456";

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

    @BeforeEach
    void cleanUp() {
        users.deleteAll();
    }

    /** Résout un défi comme le navigateur : premier nonce décimal donnant assez de bits à zéro. */
    static String solve(String challenge, int difficulty) {
        for (long n = 0; ; n++) {
            if (RegistrationChallengeService.leadingZeroBits(
                    RegistrationChallengeService.sha256(challenge + ":" + n)) >= difficulty) {
                return Long.toString(n);
            }
        }
    }

    /** Premier nonce qui NE résout PAS le défi. */
    static String wrongNonce(String challenge, int difficulty) {
        for (long n = 0; ; n++) {
            if (RegistrationChallengeService.leadingZeroBits(
                    RegistrationChallengeService.sha256(challenge + ":" + n)) < difficulty) {
                return Long.toString(n);
            }
        }
    }

    private JsonNode challenge() throws Exception {
        String body = mvc.perform(get("/api/auth/register-challenge"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.difficulty").value(8))
                .andExpect(jsonPath("$.expiresAt").isNotEmpty())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(body);
    }

    private ResultActions register(String email, String challenge, String nonce) throws Exception {
        RegistrationProof proof = challenge == null ? null : new RegistrationProof(challenge, nonce);
        return mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new RegisterRequest(email, PASSWORD, proof))));
    }

    @Test
    void theChallengeIsPublicAndASolvedProofCreatesTheAccountOnce() throws Exception {
        String challenge = challenge().get("challenge").asText();
        String nonce = solve(challenge, 8);

        register("ada@example.com", challenge, nonce).andExpect(status().isCreated());
        assertThat(users.findByEmail("ada@example.com")).isPresent();

        // Usage unique : la même preuve ne sert pas à créer un second compte.
        register("bob@example.com", challenge, nonce)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(InvalidRegistrationProofException.MESSAGE))
                .andExpect(jsonPath("$.errors").isEmpty());
        assertThat(users.findByEmail("bob@example.com")).isEmpty();
    }

    @Test
    void missingWrongOrForgedProofsAreRejectedWithoutCreatingAnAccount() throws Exception {
        String challenge = challenge().get("challenge").asText();

        register("a@example.com", null, null).andExpect(status().isBadRequest());
        register("b@example.com", challenge, wrongNonce(challenge, 8)).andExpect(status().isBadRequest());

        // Difficulté abaissée dans le défi : la signature ne correspond plus.
        String[] parts = challenge.split("\\.");
        String forged = parts[0] + "." + parts[1] + ".0." + parts[3];
        register("c@example.com", forged, "0").andExpect(status().isBadRequest());
        register("d@example.com", "not-a-challenge", "0").andExpect(status().isBadRequest());

        assertThat(users.count()).isZero();
    }
}
