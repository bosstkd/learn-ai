package com.learnai.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.learnai.support.Accounts;
import com.learnai.support.InMemoryMongo;
import com.learnai.support.RecordingMailer;
import com.learnai.user.UserRepository;
import io.micrometer.core.instrument.MeterRegistry;
import org.bson.Document;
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
 * Story #96, dette « création de comptes par un attaquant très équipé » : quels que soient ses adresses et son
 * calcul, il ne peut pas laisser plus de {@code UNVERIFIED_ACCOUNTS_MAX} comptes en attente ; au-delà, inscriptions
 * suspendues (503 + Retry-After) pour tout email (aucune énumération), exploitant alerté, comptes existants intacts.
 */
@SpringBootTest(properties = {"app.verification.unverified-max=2", "app.mail.alert.to=ops@example.com",
        "app.verification.purge-interval=PT1H"})
@AutoConfigureMockMvc
class PendingAccountLimitIntegrationTest {

    private static final String PASSWORD = "secret123456";

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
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

    @Autowired
    private MeterRegistry meters;

    @BeforeEach
    void clean() {
        users.deleteAll();
        mongo.getCollection("mail_alerts").deleteMany(new Document());
        mailer.clear();
    }

    private org.springframework.test.web.servlet.ResultActions register(String email) throws Exception {
        return mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}"));
    }

    @Test
    void signUpsArePausedOnceTooManyAccountsAwaitConfirmation() throws Exception {
        Accounts.register(mvc, mailer, "ada@example.com", PASSWORD); // confirmé : ne compte pas
        Accounts.registerUnverified(mvc, "bot1@example.com", PASSWORD);
        Accounts.registerUnverified(mvc, "bot2@example.com", PASSWORD);
        double before = meters.counter(PendingAccountLimit.METRIC).count();

        for (String email : new String[] {"bot3@example.com", "ada@example.com", "bot1@example.com"}) {
            register(email).andExpect(status().isServiceUnavailable())
                    .andExpect(header().string("Retry-After", "3600"))
                    .andExpect(jsonPath("$.message").value("New sign-ups are temporarily paused. Please try again later."));
        }
        assertThat(users.findByEmail("bot3@example.com")).isEmpty();
        assertThat(meters.counter(PendingAccountLimit.METRIC).count() - before).isEqualTo(3.0);
        assertThat(mailer.operatorAlerts()).as("une alerte regroupée").hasSize(1);
        assertThat(mailer.operatorAlerts().get(0).link()).contains("UNVERIFIED_ACCOUNTS_MAX");

        // Les comptes existants ne sont pas touchés : confirmation et connexion fonctionnent.
        Accounts.verify(mvc, mailer, "bot1@example.com");
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"ada@example.com\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk());
        // Une place libérée (confirmation) : les inscriptions reprennent.
        register("carol@example.com").andExpect(status().isCreated());
    }

    @Test
    void theDecisionIsPure() {
        assertThat(PendingAccountLimit.full(1, 2)).isFalse();
        assertThat(PendingAccountLimit.full(2, 2)).isTrue();
        assertThat(PendingAccountLimit.full(1_000_000, 0)).as("0 = sans plafond").isFalse();
    }
}
