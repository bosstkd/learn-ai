package com.learnai.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.learnai.mail.EmailKind;
import com.learnai.mail.MailQueue;
import com.learnai.mail.OutgoingEmail;
import com.learnai.support.Accounts;
import com.learnai.support.InMemoryMongo;
import com.learnai.support.MutableClock;
import com.learnai.support.RecordingMailer;
import com.learnai.user.User;
import com.learnai.user.UserRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/** Dette « comptes jamais confirmés conservés » : purge des comptes inactifs après la durée de rétention. */
@SpringBootTest
@AutoConfigureMockMvc
class UnverifiedAccountPurgeIntegrationTest {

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
    private MailQueue mailQueue;

    @Autowired
    private UnverifiedAccountPurge springPurge;

    @BeforeEach
    void clean() {
        users.deleteAll();
        mongo.getCollection("email_outbox").deleteMany(new Document());
        mailer.clear();
    }

    /** Purge à la date {@code at} (rétention par défaut : 7 jours ; lien valable 1 jour). */
    private int purgeAt(Instant at) {
        return new UnverifiedAccountPurge(mongo, mailQueue, new MutableClock(at), Duration.ofDays(7),
                Duration.ofDays(1)).purge();
    }

    @Test
    void anAccountNeverConfirmedIsDeletedAfterTheRetentionAndItsAddressCanBeReused() throws Exception {
        Accounts.registerUnverified(mvc, "ghost@example.com", PASSWORD);
        Accounts.register(mvc, mailer, "ada@example.com", PASSWORD);
        Instant created = users.findByEmail("ghost@example.com").orElseThrow().getCreatedAt();
        // E-mail encore en file pour ce compte (ex. SMTP en panne) : abandonné avec lui.
        mailQueue.enqueue(new OutgoingEmail(EmailKind.ACCOUNT_EXISTS, "ghost@example.com", "x",
                Instant.now().plus(Duration.ofDays(30))));
        mongo.getCollection("email_outbox").updateMany(new Document(),
                new Document("$set", new Document("nextAttemptAt", Date.from(Instant.now().plus(Duration.ofDays(1))))));

        assertThat(purgeAt(created.plus(Duration.ofDays(6)))).as("avant la rétention").isZero();
        assertThat(purgeAt(created.plus(Duration.ofDays(7)).plusSeconds(1))).isEqualTo(1);
        assertThat(purgeAt(created.plus(Duration.ofDays(8)))).as("idempotente").isZero();

        assertThat(users.findByEmail("ghost@example.com")).isEmpty();
        assertThat(users.findByEmail("ada@example.com")).as("compte confirmé conservé").isPresent();
        assertThat(mongo.getCollection("email_outbox").countDocuments(new Document("to", "ghost@example.com")))
                .isZero();

        // L'adresse est libre : nouvelle inscription, nouveau lien, confirmation possible.
        mailer.clear();
        Accounts.register(mvc, mailer, "ghost@example.com", PASSWORD);
        assertThat(users.findByEmail("ghost@example.com").orElseThrow().isEmailVerified()).isTrue();
    }

    @Test
    void anAccountWhoseLinkIsStillValidIsKept() throws Exception {
        Accounts.registerUnverified(mvc, "late@example.com", PASSWORD);
        User user = users.findByEmail("late@example.com").orElseThrow();
        Instant purgeDate = user.getCreatedAt().plus(Duration.ofDays(10));
        // Lien renvoyé récemment (encore valable à la date de purge).
        mongo.getCollection("users").updateOne(new Document("email", "late@example.com"),
                new Document("$set", new Document("verificationExpiresAt",
                        Date.from(purgeDate.plus(Duration.ofHours(1))))));

        assertThat(purgeAt(purgeDate)).isZero();
        assertThat(purgeAt(purgeDate.plus(Duration.ofHours(2)))).isEqualTo(1);
    }

    @Test
    void accountsCreatedBeforeEmailVerificationAreNeverPurged() {
        mongo.getCollection("users").insertOne(new Document("email", "legacy@example.com")
                .append("passwordHash", "x").append("createdAt", Date.from(Instant.parse("2020-01-01T00:00:00Z"))));

        assertThat(purgeAt(Instant.now())).isZero();
        assertThat(springPurge.purge()).isZero();
        assertThat(users.findByEmail("legacy@example.com")).isPresent();
    }

    @Test
    void retentionShorterThanTheLinkValidityIsRefused() {
        assertThatThrownBy(() -> new UnverifiedAccountPurge(mongo, mailQueue, new MutableClock(Instant.now()),
                Duration.ofHours(12), Duration.ofDays(1)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("UNVERIFIED_ACCOUNT_RETENTION");
    }
}
