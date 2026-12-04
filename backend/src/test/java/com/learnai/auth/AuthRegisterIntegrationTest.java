package com.learnai.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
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
        mailer.clear();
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
    void anAlreadyUsedEmailGetsTheSameResponseAndOnlyTheOwnerIsWarned() throws Exception {
        Accounts.register(mvc, mailer, "alan@example.com", "secret123456");
        String hashBefore = userRepository.findByEmail("alan@example.com").orElseThrow().getPasswordHash();
        String fresh = mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(body("turing@example.com", "other4567890")))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();

        String existing = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("ALAN@example.com", "other4567890")))
                .andExpect(status().isCreated())
                .andExpect(cookie().doesNotExist(SessionCookies.NAME))
                .andReturn().getResponse().getContentAsString();

        // Réponse identique (à l'adresse près) : impossible de savoir si le compte existait.
        assertThat(existing.replace("alan@", "x@")).isEqualTo(fresh.replace("turing@", "x@"));
        assertThat(userRepository.count()).isEqualTo(2);
        // Compte existant intact (le mot de passe reçu est ignoré) ; son titulaire reçoit un avis.
        assertThat(userRepository.findByEmail("alan@example.com").orElseThrow().getPasswordHash()).isEqualTo(hashBefore);
        assertThat(mailer.accountNotices("alan@example.com")).hasSize(1)
                .allSatisfy(n -> assertThat(n.link()).isEqualTo("http://localhost/"));

        // Délai minimal entre deux avis.
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(body("alan@example.com", "other4567890")))
                .andExpect(status().isCreated());
        assertThat(mailer.accountNotices("alan@example.com")).hasSize(1);
    }

    @Test
    void anUnverifiedAccountRegisteredAgainReceivesANewVerificationLink() throws Exception {
        register("hopper@example.com", "secret123456", 201);
        assertThat(mailer.sent("hopper@example.com")).hasSize(1);
        // Dernier envoi assez ancien (délai minimal entre deux liens dépassé).
        mongoTemplate.getCollection("users").updateOne(new Document("email", "hopper@example.com"),
                new Document("$set", new Document("verificationSentAt", java.util.Date.from(
                        java.time.Instant.now().minus(java.time.Duration.ofHours(1))))));

        register("hopper@example.com", "another123456", 201);

        assertThat(mailer.sent("hopper@example.com")).hasSize(2);
        assertThat(mailer.accountNotices("hopper@example.com")).isEmpty();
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
