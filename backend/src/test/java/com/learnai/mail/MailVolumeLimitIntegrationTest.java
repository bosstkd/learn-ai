package com.learnai.mail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.auth.RegisterRequest;
import com.learnai.support.InMemoryMongo;
import com.learnai.support.RecordingMailer;
import com.learnai.user.UserRepository;
import java.util.ArrayList;
import java.util.List;
import org.bson.Document;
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
 * Story #90, de bout en bout : plafond global d'emails (inscriptions venant d'adresses IP toutes différentes),
 * alerte à l'exploitant + métrique, jeton jamais en clair dans {@code email_outbox}.
 */
@SpringBootTest(properties = {"app.mail.volume.max-per-window=2", "app.mail.alert.to=ops@example.com"})
@AutoConfigureMockMvc
class MailVolumeLimitIntegrationTest {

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
    private RecordingMailer mailer;

    @Autowired
    private UserRepository users;

    @Autowired
    private MongoTemplate mongo;

    @Autowired
    private EmailOutbox outbox;

    @BeforeEach
    void cleanUp() {
        users.deleteAll();
        mailer.clear();
        mongo.remove(new Query(), OutboxEmail.class);
        mongo.remove(new Query(), MailVolumeWindow.class);
        mongo.getCollection(MailAlerts.COLLECTION).deleteMany(new Document());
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

    @Test
    void aDistributedSignUpFloodIsCappedGloballyAndTheOperatorIsAlerted() throws Exception {
        register("10.0.0.1", "a@example.com").andExpect(jsonPath("$.verificationEmailSent").value(true));
        register("10.0.0.2", "b@example.com").andExpect(jsonPath("$.verificationEmailSent").value(true));
        register("10.0.0.3", "c@example.com").andExpect(status().isCreated())
                .andExpect(jsonPath("$.verificationEmailSent").value(false));
        register("10.0.0.4", "d@example.com").andExpect(jsonPath("$.verificationEmailSent").value(false));

        assertThat(mailer.sent("c@example.com")).isEmpty();
        assertThat(mailer.operatorAlerts()).as("une alerte, hors plafond").singleElement()
                .satisfies(a -> assertThat(a.to()).isEqualTo("ops@example.com"));
        assertThat(users.findByEmail("c@example.com")).as("compte créé : lien redemandable plus tard").isPresent();

        mvc.perform(get("/actuator/metrics/" + MailAlerts.REJECTED_METRIC))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.measurements[0].value").value(2.0));
        mvc.perform(get("/actuator/metrics/" + MailAlerts.REJECTED_METRIC).with(r -> {
            r.setRemoteAddr("10.0.0.9");
            return r;
        })).andExpect(r -> assertThat(r.getResponse().getStatus()).as("hors du conteneur : refusé").isIn(401, 403));
    }

    @Test
    void theVerificationTokenNeverAppearsInTheOutboxCollection() throws Exception {
        mailer.failNext(); // l'email reste en file
        register("10.0.1.1", "e@example.com").andExpect(jsonPath("$.verificationEmailSent").value(true));
        List<String> stored = mongo.getCollection("email_outbox").find().map(Document::toJson)
                .into(new ArrayList<>());
        assertThat(stored).hasSize(1);

        mongo.updateMulti(new Query(), new org.springframework.data.mongodb.core.query.Update()
                .set("nextAttemptAt", java.time.Instant.now().minusSeconds(1)), OutboxEmail.class);
        assertThat(outbox.deliverDue()).isEqualTo(1);
        String token = mailer.last("e@example.com").orElseThrow().token();
        assertThat(stored.get(0)).doesNotContain(token).doesNotContain("verify-email");
    }
}
