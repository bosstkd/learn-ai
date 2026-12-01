package com.learnai.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.support.Accounts;
import com.learnai.support.InMemoryMongo;
import com.learnai.support.RecordingMailer;
import com.learnai.support.Sessions;
import com.learnai.user.User;
import com.learnai.user.UserRepository;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.bcrypt.BCrypt;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
class AuthRegisterIntegrationTest {

    @DynamicPropertySource
    static void mongoProperties(DynamicPropertyRegistry registry) {
        InMemoryMongo.register(registry);
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private MongoTemplate mongoTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private RecordingMailer mailer;

    @BeforeEach
    void cleanUp() {
        userRepository.deleteAll();
    }

    private String body(String email, String password) throws Exception {
        return objectMapper.writeValueAsString(new RegisterRequest(email, password));
    }

    private MvcResult register(String email, String password, int expectedStatus) throws Exception {
        return mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(email, password)))
                .andExpect(status().is(expectedStatus))
                .andReturn();
    }

    @Test
    void registersInactiveUserWithoutSessionThenVerificationLinkOpensSession() throws Exception {
        MvcResult result = register("Ada@Example.com ", "secret123456", 201);

        JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
        assertThat(json.get("email").asText()).isEqualTo("ada@example.com");
        assertThat(json.get("verificationRequired").asBoolean()).isTrue();
        assertThat(json.get("verificationEmailSent").asBoolean()).isTrue();
        assertThat(json.has("passwordHash")).isFalse();
        assertThat(json.has("token")).as("le JWT n'est jamais exposé au JavaScript").isFalse();
        assertThat(json.has("user")).as("aucune session avant confirmation").isFalse();
        assertThat(Sessions.token(result)).as("compte inactif : pas de cookie de session").isNull();
        assertThat(userRepository.findByEmail("ada@example.com").orElseThrow().isEmailVerified()).isFalse();

        MvcResult verified = Accounts.verify(mvc, mailer, "ada@example.com");
        JsonNode session = objectMapper.readTree(verified.getResponse().getContentAsString());
        assertThat(session.get("user").get("email").asText()).isEqualTo("ada@example.com");
        assertThat(session.get("user").get("id").asText()).isNotBlank();
        assertThat(session.get("expiresAt").asText()).isNotBlank();
        assertThat(session.has("token")).isFalse();
        String token = Sessions.token(verified);
        assertThat(token).isNotBlank();
        assertThat(verified.getResponse().getHeader("Set-Cookie")).contains("HttpOnly").contains("SameSite=Strict");

        mvc.perform(get("/api/auth/me").cookie(Sessions.cookie(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("ada@example.com"));
    }

    @Test
    void storesPasswordHashedWithBcryptNeverInClear() throws Exception {
        register("grace@example.com", "secret123456", 201);

        User user = userRepository.findByEmail("grace@example.com").orElseThrow();
        assertThat(user.getPasswordHash()).startsWith("$2").isNotEqualTo("secret123456");
        assertThat(BCrypt.checkpw("secret123456", user.getPasswordHash())).isTrue();

        Document raw = mongoTemplate.getCollection("users").find().first();
        assertThat(raw).isNotNull();
        assertThat(raw.toJson()).doesNotContain("secret123456");
        assertThat(raw.keySet()).doesNotContain("password");
    }

    @Test
    void rejectsAlreadyUsedEmailWithExplicitMessage() throws Exception {
        register("alan@example.com", "secret123456", 201);

        mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("ALAN@example.com", "other4567890")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("An account already exists with this email address."))
                .andExpect(jsonPath("$.errors.email").exists());

        assertThat(userRepository.count()).isEqualTo(1);
    }

    @Test
    void emailHasUniqueIndexInMongo() {
        boolean unique = mongoTemplate.indexOps(User.class).getIndexInfo().stream()
                .anyMatch(i -> i.isUnique() && i.getIndexFields().stream()
                        .anyMatch(f -> f.getKey().equals("email")));
        assertThat(unique).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"short1", "secret123", "secret12345", "onlyletters", "123456789012", "", "abc 12"})
    void rejectsWeakPasswords(String password) throws Exception {
        mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("weak@example.com", password)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.password").exists());
        assertThat(userRepository.count()).isZero();
    }

    @Test
    void rejectsPasswordLongerThanBcryptLimit() throws Exception {
        mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("long@example.com", "é1".repeat(30))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.password").exists());
    }

    @ParameterizedTest
    @ValueSource(strings = {"not-an-email", "", "a@"})
    void rejectsInvalidEmail(String email) throws Exception {
        mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(email, "secret123456")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.email").exists());
    }

    @Test
    void meRequiresValidToken() throws Exception {
        mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/me").cookie(Sessions.cookie("invalid")))
                .andExpect(status().isUnauthorized());
    }
}
