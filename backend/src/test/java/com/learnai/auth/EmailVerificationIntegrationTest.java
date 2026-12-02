package com.learnai.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.support.Accounts;
import com.learnai.support.InMemoryMongo;
import com.learnai.support.RecordingMailer;
import com.learnai.support.Sessions;
import com.learnai.user.User;
import com.learnai.user.UserRepository;
import java.time.Instant;
import java.util.Map;
import org.bson.Document;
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
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

/** Story #66 : le compte n'est actif qu'après confirmation de l'email par le lien reçu. */
@SpringBootTest
@AutoConfigureMockMvc
class EmailVerificationIntegrationTest {

    private static final String EMAIL = "ada@example.com";
    private static final String PASSWORD = "secret123456";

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
    private MongoTemplate mongo;

    @Autowired
    private PasswordEncoder encoder;

    @Autowired
    private ObjectMapper json;

    @Autowired
    private com.learnai.mail.EmailOutbox outbox;

    @BeforeEach
    void setUp() {
        users.deleteAll();
        attempts.deleteAll();
        mailer.clear();
    }

    private ResultActions login(String email, String password) throws Exception {
        return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new LoginRequest(email, password))));
    }

    private ResultActions verify(String token) throws Exception {
        return mvc.perform(post("/api/auth/verify-email").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("token", token))));
    }

    private ResultActions resend(String email) throws Exception {
        return mvc.perform(post("/api/auth/resend-verification").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", email))));
    }

    private void allowImmediateResend() {
        mongo.updateFirst(Query.query(Criteria.where("email").is(EMAIL)),
                new Update().set("verificationSentAt", Instant.now().minusSeconds(120)), User.class);
    }

    @Test
    void registrationSendsOneVerificationLinkToTheNormalizedAddress() throws Exception {
        Accounts.registerUnverified(mvc, " Ada@Example.com", PASSWORD);

        assertThat(mailer.sent(EMAIL)).hasSize(1);
        RecordingMailer.Sent mail = mailer.last(EMAIL).orElseThrow();
        assertThat(mail.link()).startsWith("http://localhost/verify-email?token=");
        assertThat(mail.token()).matches("[A-Za-z0-9_-]{43}");
    }

    @Test
    void linkIgnoresForgedHostHeaders() throws Exception {
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .header("Host", "attacker.example")
                        .header("X-Forwarded-Proto", "https").header("X-Forwarded-Host", "attacker.example")
                        .content(json.writeValueAsString(new RegisterRequest(EMAIL, PASSWORD))))
                .andExpect(status().isCreated());

        assertThat(mailer.last(EMAIL).orElseThrow().link())
                .as("APP_PUBLIC_URL seule").startsWith("http://localhost/verify-email?token=");
    }

    @Test
    void onlyTheTokenHashIsStored() throws Exception {
        Accounts.registerUnverified(mvc, EMAIL, PASSWORD);
        String token = mailer.last(EMAIL).orElseThrow().token();

        Document raw = mongo.getCollection("users").find().first();
        assertThat(raw).isNotNull();
        assertThat(raw.toJson()).doesNotContain(token);
        assertThat(raw.getBoolean("emailVerified")).isFalse();
        assertThat(raw.getString("verificationTokenHash")).isEqualTo(EmailVerificationService.hash(token));
    }

    @Test
    void unverifiedAccountCannotSignInEvenWithTheRightPassword() throws Exception {
        Accounts.registerUnverified(mvc, EMAIL, PASSWORD);

        MvcResult result = login(EMAIL, PASSWORD)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value(
                        "Please confirm your email address before signing in. Check your inbox for the verification link."))
                .andExpect(jsonPath("$.errors.email").value("Email address not verified."))
                .andReturn();
        assertThat(Sessions.token(result)).isNull();
    }

    @Test
    void wrongPasswordOnUnverifiedAccountStaysA401WithoutRevealingTheState() throws Exception {
        Accounts.registerUnverified(mvc, EMAIL, PASSWORD);

        login(EMAIL, "wrongpass12345")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Invalid email or password."));
    }

    @Test
    void verifiedAccountCanSignIn() throws Exception {
        Accounts.register(mvc, mailer, EMAIL, PASSWORD);

        MvcResult result = login(EMAIL, PASSWORD).andExpect(status().isOk()).andReturn();
        assertThat(Sessions.token(result)).isNotBlank();
        User user = users.findByEmail(EMAIL).orElseThrow();
        assertThat(user.isEmailVerified()).isTrue();
        assertThat(user.getEmailVerifiedAt()).isNotNull();
        assertThat(user.getVerificationTokenHash()).isNull();
    }

    @Test
    void verificationLinkIsSingleUse() throws Exception {
        Accounts.registerUnverified(mvc, EMAIL, PASSWORD);
        String token = mailer.last(EMAIL).orElseThrow().token();

        verify(token).andExpect(status().isOk());
        verify(token)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("This verification link is invalid or has expired."))
                .andExpect(jsonPath("$.errors.token").exists());
    }

    @Test
    void unknownOrMalformedTokenIsRejected() throws Exception {
        verify("not-a-real-token").andExpect(status().isBadRequest());
        verify("").andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.token").exists());
        verify("x".repeat(200)).andExpect(status().isBadRequest());
    }

    @Test
    void expiredLinkIsRejectedAndAccountStaysInactive() throws Exception {
        Accounts.registerUnverified(mvc, EMAIL, PASSWORD);
        String token = mailer.last(EMAIL).orElseThrow().token();
        mongo.updateFirst(Query.query(Criteria.where("email").is(EMAIL)),
                new Update().set("verificationExpiresAt", Instant.now().minusSeconds(1)), User.class);

        verify(token).andExpect(status().isBadRequest());
        login(EMAIL, PASSWORD).andExpect(status().isForbidden());
    }

    @Test
    void resendSendsANewLinkAndInvalidatesThePreviousOne() throws Exception {
        Accounts.registerUnverified(mvc, EMAIL, PASSWORD);
        String first = mailer.last(EMAIL).orElseThrow().token();
        allowImmediateResend();

        resend("ADA@example.com").andExpect(status().isAccepted());

        assertThat(mailer.sent(EMAIL)).hasSize(2);
        String second = mailer.last(EMAIL).orElseThrow().token();
        assertThat(second).isNotEqualTo(first);
        verify(first).andExpect(status().isBadRequest());
        verify(second).andExpect(status().isOk());
    }

    @Test
    void resendIsThrottled() throws Exception {
        Accounts.registerUnverified(mvc, EMAIL, PASSWORD);

        resend(EMAIL).andExpect(status().isAccepted());

        assertThat(mailer.sent(EMAIL)).as("délai minimal entre deux envois").hasSize(1);
    }

    @Test
    void resendNeverRevealsWhetherAnAccountExists() throws Exception {
        resend("nobody@example.com").andExpect(status().isAccepted());
        Accounts.register(mvc, mailer, EMAIL, PASSWORD);
        allowImmediateResend();
        resend(EMAIL).andExpect(status().isAccepted());

        assertThat(mailer.sent("nobody@example.com")).isEmpty();
        assertThat(mailer.sent(EMAIL)).as("compte déjà vérifié : aucun nouvel envoi").hasSize(1);
        resend("not-an-email").andExpect(status().isBadRequest());
    }

    @Test
    void smtpFailureStillCreatesTheAccountAndTheEmailIsRetriedFromTheQueue() throws Exception {
        mailer.failNext();

        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(new RegisterRequest(EMAIL, PASSWORD))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.verificationRequired").value(true))
                .andExpect(jsonPath("$.verificationEmailSent").value(true)); // en file d'envoi
        assertThat(mailer.sent(EMAIL)).isEmpty();
        Document pending = mongo.getCollection("email_outbox").find(new Document("to", EMAIL)).first();
        assertThat(pending).isNotNull();
        assertThat(pending.getInteger("attempts")).isEqualTo(1);

        // Nouvelle tentative à l'échéance (planifiée ; ici avancée à maintenant).
        mongo.getCollection("email_outbox").updateOne(new Document("to", EMAIL),
                new Document("$set", new Document("nextAttemptAt", java.util.Date.from(Instant.now().minusSeconds(1)))));
        assertThat(outbox.deliverDue()).isEqualTo(1);
        assertThat(mongo.getCollection("email_outbox").countDocuments(new Document("to", EMAIL))).isZero();
        Accounts.verify(mvc, mailer, EMAIL);
        login(EMAIL, PASSWORD).andExpect(status().isOk());
    }

    @Test
    void accountsCreatedBeforeEmailVerificationKeepSigningIn() throws Exception {
        mongo.getCollection("users").insertOne(new Document("email", "legacy@example.com")
                .append("passwordHash", encoder.encode(PASSWORD))
                .append("createdAt", java.util.Date.from(Instant.now())));

        MvcResult result = login("legacy@example.com", PASSWORD).andExpect(status().isOk()).andReturn();
        mvc.perform(get("/api/auth/me").cookie(Sessions.cookie(Sessions.token(result))))
                .andExpect(status().isOk());
    }
}
