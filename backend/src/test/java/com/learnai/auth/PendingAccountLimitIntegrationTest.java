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

    /** Vieillit le compte en attente (comme s'il avait été créé il y a {@code age}). */
    private void age(String email, java.time.Duration age) {
        mongo.getCollection("users").updateOne(new Document("email", email), new Document("$set",
                new Document("createdAt", java.util.Date.from(java.time.Instant.now().minus(age)))));
    }

    /**
     * Story #104 : pendant une vague d'inscriptions, un vrai nouveau visiteur n'attend plus la purge (7 jours) : le
     * plus ancien compte en attente (plus vieux que UNVERIFIED_ACCOUNTS_EVICTION_MIN_AGE) lui cède sa place.
     */
    @Test
    void theOldestPendingAccountMakesRoomForANewVisitor() throws Exception {
        Accounts.register(mvc, mailer, "ada@example.com", PASSWORD); // confirmé : jamais retiré
        age("ada@example.com", java.time.Duration.ofDays(3));
        Accounts.registerUnverified(mvc, "bot1@example.com", PASSWORD);
        Accounts.registerUnverified(mvc, "bot2@example.com", PASSWORD);
        age("bot1@example.com", java.time.Duration.ofHours(3));
        age("bot2@example.com", java.time.Duration.ofHours(2));
        double before = meters.counter(PendingAccountLimit.EVICTED_METRIC).count();

        register("carol@example.com").andExpect(status().isCreated());

        assertThat(users.findByEmail("carol@example.com")).isPresent();
        assertThat(users.findByEmail("bot1@example.com")).as("le plus ancien en attente").isEmpty();
        assertThat(users.findByEmail("bot2@example.com")).isPresent();
        assertThat(users.findByEmail("ada@example.com")).as("compte confirmé intact").isPresent();
        assertThat(meters.counter(PendingAccountLimit.EVICTED_METRIC).count() - before).isEqualTo(1.0);
        assertThat(mailer.operatorAlerts()).hasSize(1);
        assertThat(mailer.operatorAlerts().get(0).link()).contains("UNVERIFIED_ACCOUNTS_EVICTION_MIN_AGE");

        // bot2 (2 h) remplacé à son tour ; carol (récente) reste protégée => 503 au suivant, Retry-After = instant
        // où carol deviendra remplaçable (environ 1 h), borné par l'intervalle de purge.
        register("dan@example.com").andExpect(status().isCreated());
        assertThat(users.findByEmail("bot2@example.com")).isEmpty();
        age("carol@example.com", java.time.Duration.ofMinutes(50));
        register("eve@example.com").andExpect(status().isServiceUnavailable())
                .andExpect(header().string("Retry-After", org.hamcrest.Matchers.matchesPattern("(59[0-9]|600)")));
        assertThat(users.findByEmail("carol@example.com")).isPresent();

        // L'ancien visiteur retiré peut se réinscrire dès qu'une place se libère (même réponse 201).
        age("carol@example.com", java.time.Duration.ofHours(2));
        register("bot1@example.com").andExpect(status().isCreated());
    }

    @Test
    void thePauseLastsUntilTheOldestPendingAccountCanBeReplaced() {
        java.time.Instant now = java.time.Instant.parse("2026-12-05T10:00:00Z");
        java.time.Duration hour = java.time.Duration.ofHours(1);
        assertThat(PendingAccountLimit.pausedFor(now.minusSeconds(600), now, hour, hour))
                .isEqualTo(java.time.Duration.ofMinutes(50));
        assertThat(PendingAccountLimit.pausedFor(now, now, java.time.Duration.ofHours(5), hour)).as("plafonné")
                .isEqualTo(hour);
        assertThat(PendingAccountLimit.pausedFor(now.minus(hour), now, hour, hour)).as("au moins 1 s")
                .isEqualTo(java.time.Duration.ofSeconds(1));
        assertThat(PendingAccountLimit.pausedFor(null, now, hour, hour)).isEqualTo(hour);
    }

    @Test
    void theDecisionIsPure() {
        assertThat(PendingAccountLimit.full(1, 2)).isFalse();
        assertThat(PendingAccountLimit.full(2, 2)).isTrue();
        assertThat(PendingAccountLimit.full(1_000_000, 0)).as("0 = sans plafond").isFalse();
    }
}
