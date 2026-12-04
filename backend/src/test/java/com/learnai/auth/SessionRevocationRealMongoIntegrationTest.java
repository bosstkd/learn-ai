package com.learnai.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.learnai.support.Accounts;
import com.learnai.support.RealMongo;
import com.learnai.support.RecordingMailer;
import com.learnai.support.Sessions;
import com.learnai.user.UserRepository;
import com.mongodb.client.MongoClient;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Déconnexion de tous les appareils sur un VRAI MongoDB (story #82) : le document {@code user:<id>} de
 * {@code revoked_sessions} est une date BSON couverte par l'index TTL, gardé tant qu'une session peut encore
 * être valide, puis supprimé par le serveur lui-même (mongo-java-server ne simule pas la purge TTL).
 */
@EnabledIf("com.learnai.support.RealMongo#available")
@SpringBootTest
@AutoConfigureMockMvc
class SessionRevocationRealMongoIntegrationTest {

    private static final String PASSWORD = "secret123456";
    /** Le moniteur TTL tourne toutes les 60 s par défaut : délai d'attente si on ne peut pas l'accélérer. */
    private static final Duration TTL_DEADLINE = Duration.ofSeconds(150);

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        RealMongo.register(registry);
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private MongoTemplate mongo;

    @Autowired
    private MongoClient client;

    @Autowired
    private UserRepository users;

    @Autowired
    private RevokedSessionRepository revocations;

    @Autowired
    private SessionService sessions;

    @Autowired
    private JwtService jwt;

    @Autowired
    private RecordingMailer mailer;

    @BeforeEach
    void cleanUp() {
        users.deleteAll();
        revocations.deleteAll();
        sessions.clearCache();
        mailer.clear();
    }

    private Document revocation(String id) {
        return mongo.getCollection("revoked_sessions").find(new Document("_id", id)).first();
    }

    @Test
    void logoutEverywhereStoresADateCoveredByTheTtlIndexForTheMaximumSessionAge() throws Exception {
        String laptop = Sessions.token(Accounts.register(mvc, mailer, "ada@example.com", PASSWORD));
        String userId = users.findByEmail("ada@example.com").orElseThrow().getId();

        mvc.perform(post("/api/auth/logout-all").cookie(Sessions.cookie(laptop))).andExpect(status().isNoContent());

        Document stored = revocation(RevokedSession.forUser(userId));
        assertThat(stored).isNotNull();
        // L'index TTL n'agit que sur un champ de type date BSON.
        assertThat(stored.get("expiresAt")).isInstanceOf(Date.class);
        assertThat(stored.get("revokedBefore")).isInstanceOf(Date.class);
        Instant revokedBefore = stored.getDate("revokedBefore").toInstant();
        assertThat(stored.getDate("expiresAt").toInstant()).isEqualTo(revokedBefore.plus(jwt.maxSessionAge()));

        Document ttl = null;
        for (Document index : mongo.getCollection("revoked_sessions").listIndexes()) {
            if ("ttl_revoked_sessions".equals(index.getString("name"))) {
                ttl = index;
            }
        }
        assertThat(ttl).isNotNull();
        assertThat(ttl.get("key", Document.class).keySet()).containsExactly("expiresAt");
        assertThat(((Number) ttl.get("expireAfterSeconds")).longValue()).isZero();

        // Relu sur le serveur (cache vidé) : l'ancienne session est refusée, une nouvelle est acceptée.
        sessions.clearCache();
        mvc.perform(get("/api/auth/me").cookie(Sessions.cookie(laptop))).andExpect(status().isUnauthorized());
        String fresh = Sessions.token(mvc.perform(post("/api/auth/login").contentType("application/json")
                .content("{\"email\":\"ada@example.com\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk()).andReturn());
        mvc.perform(get("/api/auth/me").cookie(Sessions.cookie(fresh))).andExpect(status().isOk());
    }

    @Test
    void theServerPurgesAnExpiredLogoutEverywhereDocumentButKeepsTheLiveOnes() throws Exception {
        Instant now = Instant.now();
        String expired = RevokedSession.forUser("expired-user");
        String live = RevokedSession.forUser("live-user");
        revocations.save(new RevokedSession(expired, now.minusSeconds(5), now.minus(jwt.maxSessionAge())));
        revocations.save(new RevokedSession(live, now.plus(jwt.maxSessionAge()), now));

        Integer previous = ttlMonitorSleepSecs(1);
        try {
            long deadline = System.nanoTime() + TTL_DEADLINE.toNanos();
            while (revocation(expired) != null && System.nanoTime() < deadline) {
                Thread.sleep(250);
            }
        } finally {
            if (previous != null) {
                ttlMonitorSleepSecs(previous);
            }
        }
        assertThat(revocation(expired)).as("purged by the TTL monitor of the server").isNull();
        assertThat(revocation(live)).as("still needed: kept until the maximum session age").isNotNull();
    }

    /** Accélère le moniteur TTL du serveur ; renvoie l'ancienne valeur, ou null si le serveur le refuse. */
    private Integer ttlMonitorSleepSecs(int seconds) {
        try {
            Document result = client.getDatabase("admin")
                    .runCommand(new Document("setParameter", 1).append("ttlMonitorSleepSecs", seconds));
            return ((Number) result.get("was")).intValue();
        } catch (RuntimeException notAllowed) {
            return null; // serveur géré sans droits d'administration : on attend le cycle normal (60 s)
        }
    }
}
