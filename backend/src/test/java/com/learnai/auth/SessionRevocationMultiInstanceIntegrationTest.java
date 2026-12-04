package com.learnai.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.learnai.support.Accounts;
import com.learnai.support.InMemoryMongo;
import com.learnai.support.RecordingMailer;
import com.learnai.support.Sessions;
import com.learnai.user.UserRepository;
import java.time.Clock;
import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Plusieurs backends : une déconnexion faite par une AUTRE instance (second {@link SessionService} sur la même
 * base) est prise en compte par celle-ci dès la relecture du compteur partagé (intervalle PT0S ici), malgré le
 * cache de 30 s.
 */
@SpringBootTest(properties = {"app.session.revocation-cache-ttl=PT30S",
        "app.session.revocation-check-interval=PT0S"})
@AutoConfigureMockMvc
class SessionRevocationMultiInstanceIntegrationTest {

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
    private SessionService sessions;

    @Autowired
    private RevokedSessionRepository revoked;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private MongoTemplate mongo;

    @Autowired
    private Clock clock;

    private SessionService otherInstance;
    private String token;

    @BeforeEach
    void setUp() throws Exception {
        users.deleteAll();
        revoked.deleteAll();
        sessions.clearCache();
        otherInstance = new SessionService(revoked, jwtService, clock, Duration.ofSeconds(30),
                new MongoRevocationVersions(mongo, clock), Duration.ofSeconds(1));
        token = Sessions.token(Accounts.register(mvc, mailer, "ada@example.com", "secret123456"));
    }

    @Test
    void aLogoutOnAnotherInstanceIsRefusedHereAtOnce() throws Exception {
        mvc.perform(get("/api/auth/me").cookie(Sessions.cookie(token))).andExpect(status().isOk()); // en cache
        long before = new MongoRevocationVersions(mongo, clock).current();

        otherInstance.revoke(token);

        assertThat(new MongoRevocationVersions(mongo, clock).current()).isEqualTo(before + 1);
        mvc.perform(get("/api/auth/me").cookie(Sessions.cookie(token))).andExpect(status().isUnauthorized());
    }

    @Test
    void aLogoutEverywhereOnAnotherInstanceIsRefusedHereAtOnce() throws Exception {
        mvc.perform(get("/api/auth/me").cookie(Sessions.cookie(token))).andExpect(status().isOk());
        String userId = jwtService.parse(token).orElseThrow().userId();

        otherInstance.revokeAll(userId);

        mvc.perform(get("/api/auth/me").cookie(Sessions.cookie(token))).andExpect(status().isUnauthorized());
    }
}
