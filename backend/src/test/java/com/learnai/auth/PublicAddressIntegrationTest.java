package com.learnai.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.learnai.support.Accounts;
import com.learnai.support.InMemoryMongo;
import com.learnai.support.RecordingMailer;
import com.learnai.support.Sessions;
import com.learnai.user.UserRepository;
import jakarta.servlet.http.Cookie;
import org.bson.Document;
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

/**
 * Story #96, dette « liens d'email non cliquables en environnement de test sans APP_PUBLIC_URL » : un
 * administrateur confirme en ligne l'adresse publique (celle de son navigateur) ; les liens des emails suivants
 * l'utilisent, sans redéploiement. Réservé aux administrateurs, adresse validée, retour à APP_PUBLIC_URL possible.
 */
@SpringBootTest(properties = {"app.admin.emails=owner@example.com",
        "app.verification.public-url=http://localhost:8080/test/learn-ai/"})
@AutoConfigureMockMvc
class PublicAddressIntegrationTest {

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
    private MongoTemplate mongo;

    private Cookie owner;
    private Cookie learner;

    @BeforeEach
    void setUp() throws Exception {
        users.deleteAll();
        mongo.getCollection(PublicAddress.COLLECTION).deleteMany(new Document());
        mailer.clear();
        owner = Sessions.cookie(Sessions.token(Accounts.register(mvc, mailer, "owner@example.com", "secret123456")));
        learner = Sessions.cookie(Sessions.token(Accounts.register(mvc, mailer, "ada@example.com", "secret123456")));
    }

    @AfterEach
    void tearDown() {
        mongo.getCollection(PublicAddress.COLLECTION).deleteMany(new Document());
    }

    private String resetLink() throws Exception {
        mailer.clear();
        // Délai minimal entre deux liens (EMAIL_VERIFICATION_RESEND_COOLDOWN) levé pour le test.
        mongo.getCollection("users").updateMany(new Document(),
                new Document("$unset", new Document("passwordResetSentAt", "")));
        mvc.perform(post("/api/auth/forgot-password").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"ada@example.com\"}")).andExpect(status().isAccepted());
        return mailer.passwordResets("ada@example.com").get(0).link();
    }

    private void setUrl(Cookie by, String body, int expected) throws Exception {
        mvc.perform(put("/api/admin/public-url").cookie(by).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().is(expected));
    }

    @Test
    void anAdministratorMakesTheEmailLinksClickableWithoutRedeploying() throws Exception {
        assertThat(resetLink()).startsWith("http://localhost:8080/test/learn-ai/reset-password?token=");
        mvc.perform(get("/api/admin/public-url").cookie(owner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.configured").value("http://localhost:8080/test/learn-ai/"))
                .andExpect(jsonPath("$.configuredLocalOnly").value(true))
                .andExpect(jsonPath("$.effectiveLocalOnly").value(true))
                .andExpect(jsonPath("$.stored").doesNotExist());

        setUrl(owner, "{\"url\":\"https://devpilot.example.org/test/learn-ai\"}", 200);
        mvc.perform(get("/api/admin/public-url").cookie(owner))
                .andExpect(jsonPath("$.effective").value("https://devpilot.example.org/test/learn-ai/"))
                .andExpect(jsonPath("$.effectiveLocalOnly").value(false))
                .andExpect(jsonPath("$.stored.setBy").value("owner@example.com"));
        assertThat(resetLink()).startsWith("https://devpilot.example.org/test/learn-ai/reset-password?token=");

        // Lien de vérification d'une inscription aussi.
        mailer.clear();
        Accounts.registerUnverified(mvc, "bob@example.com", "secret123456");
        assertThat(mailer.last("bob@example.com").orElseThrow().link())
                .startsWith("https://devpilot.example.org/test/learn-ai/verify-email?token=");

        mvc.perform(delete("/api/admin/public-url").cookie(owner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.effective").value("http://localhost:8080/test/learn-ai/"));
        assertThat(resetLink()).startsWith("http://localhost:8080/test/learn-ai/reset-password?token=");
    }

    @Test
    void onlyAdministratorsChooseTheAddressAndItMustBeAnAbsoluteHttpUrl() throws Exception {
        setUrl(learner, "{\"url\":\"https://evil.example/\"}", 403);
        mvc.perform(get("/api/admin/public-url").cookie(learner)).andExpect(status().isForbidden());
        for (String invalid : new String[] {"{\"url\":\"/test/learn-ai/\"}", "{\"url\":\"javascript:alert(1)\"}",
                "{\"url\":\"https://a.org/?next=x\"}", "{\"url\":\"https://user:pw@a.org/\"}", "{}"}) {
            mvc.perform(put("/api/admin/public-url").cookie(owner).contentType(MediaType.APPLICATION_JSON)
                    .content(invalid)).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("Invalid public address."))
                    .andExpect(jsonPath("$.errors.url").exists());
        }
        assertThat(resetLink()).as("rien enregistré").startsWith("http://localhost:8080/test/learn-ai/");
    }

    @Test
    void anUnreadableSettingFallsBackToTheConfiguredAddress() throws Exception {
        mongo.getCollection(PublicAddress.COLLECTION).insertOne(new Document("_id", PublicAddress.ID)
                .append("url", "ftp://broken"));
        assertThat(resetLink()).startsWith("http://localhost:8080/test/learn-ai/");
    }

    @Test
    void parsingIsPure() {
        assertThat(PublicAddress.parse(" https://a.org/x ")).contains("https://a.org/x/");
        assertThat(PublicAddress.parse("HTTP://a.org")).contains("HTTP://a.org/");
        assertThat(PublicAddress.parse("https:///x")).isEmpty();
        assertThat(PublicAddress.parse("https://a.org/#f")).isEmpty();
        assertThat(PublicAddress.parse(null)).isEmpty();
    }
}
