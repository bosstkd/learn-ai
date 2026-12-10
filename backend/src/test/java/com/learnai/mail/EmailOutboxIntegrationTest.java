package com.learnai.mail;

import static org.assertj.core.api.Assertions.assertThat;

import com.learnai.support.InMemoryMongo;
import com.learnai.support.MutableClock;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.task.SyncTaskExecutor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Dette « envoi d'email synchrone » : la file d'envoi ({@code email_outbox}) rend la main sans attendre le serveur
 * SMTP, retente les envois échoués (délai doublé) puis abandonne, et n'envoie qu'une fois.
 */
@SpringBootTest
class EmailOutboxIntegrationTest {

    private static final Instant NOW = Instant.parse("2026-12-01T10:00:00Z");
    private static final String TO = "ada@example.com";

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        InMemoryMongo.register(registry);
    }

    @Autowired
    private MongoTemplate mongo;

    private final MutableClock clock = new MutableClock(NOW);
    private final ScriptedMailer mailer = new ScriptedMailer();

    @BeforeEach
    void clean() {
        mongo.remove(new Query(), OutboxEmail.class);
        mongo.remove(new Query(), MailVolumeWindow.class);
        mongo.getCollection(MailAlerts.COLLECTION).deleteMany(new org.bson.Document());
    }

    /** Facteur d'envoi scripté : échoue {@code failures} fois, peut bloquer jusqu'à {@code release}. */
    static class ScriptedMailer implements VerificationMailer {
        final List<String> sent = new ArrayList<>();
        final AtomicInteger calls = new AtomicInteger();
        volatile int failures;
        volatile int alertFailures;
        volatile CountDownLatch release;

        @Override
        public void sendVerification(String to, String link) {
            calls.incrementAndGet();
            try {
                if (release != null && !release.await(10, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("not released");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            if (failures > 0) {
                failures--;
                throw new MailDeliveryException("SMTP down", new RuntimeException("simulated"));
            }
            synchronized (sent) {
                sent.add("verify:" + to + ":" + link);
            }
        }

        @Override
        public void sendReviewReminder(String to, String link, int dueCount, EmailContext context) {
            calls.incrementAndGet();
            synchronized (sent) {
                sent.add("reminder:" + to + ":" + dueCount + ":" + link);
            }
        }

        @Override
        public void sendAccountExists(String to, String signInLink) {
            calls.incrementAndGet();
            synchronized (sent) {
                sent.add("notice:" + to + ":" + signInLink);
            }
        }

        @Override
        public void sendPasswordReset(String to, String link) {
            calls.incrementAndGet();
            synchronized (sent) {
                sent.add("reset:" + to + ":" + link);
            }
        }

        @Override
        public void sendOperatorAlert(String to, String text) {
            if (alertFailures > 0) {
                alertFailures--;
                throw new MailDeliveryException("SMTP down", new RuntimeException("simulated"));
            }
            synchronized (sent) {
                sent.add("alert:" + to + ":" + text.lines().findFirst().orElse(""));
            }
        }
    }

    private final LinkSealer sealer = LinkSealer.random();
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();

    private EmailOutbox outbox(int maxAttempts) {
        return outbox(maxAttempts, MailVolumeLimiter.UNLIMITED, "");
    }

    private EmailOutbox outbox(int maxAttempts, MailVolumeLimiter volume, String alertTo) {
        return new EmailOutbox(mongo, mailer, clock, maxAttempts, Duration.ofMinutes(1), Duration.ofMinutes(2),
                new SyncTaskExecutor(), sealer, volume,
                new MailAlerts(mongo, clock, meters, alertTo, Duration.ofHours(1)));
    }

    private double metric(String name, EmailKind kind) {
        var counter = meters.find(name).tag("kind", kind.name()).counter();
        return counter == null ? 0 : counter.count();
    }

    private static OutgoingEmail verification(String link) {
        return new OutgoingEmail(EmailKind.VERIFICATION, TO, link, NOW.plus(Duration.ofDays(1)));
    }

    private OutboxEmail stored() {
        return mongo.findById(OutboxEmail.key(EmailKind.VERIFICATION, TO), OutboxEmail.class);
    }

    @Test
    void enqueueReturnsWithoutWaitingForTheSmtpServer() throws Exception {
        mailer.release = new CountDownLatch(1); // serveur SMTP qui ne répond pas
        ExecutorService background = Executors.newSingleThreadExecutor();
        try {
            EmailOutbox outbox = new EmailOutbox(mongo, mailer, clock, 3, Duration.ofMinutes(1),
                    Duration.ofMinutes(2), background, sealer, MailVolumeLimiter.UNLIMITED,
                    new MailAlerts(mongo, clock, meters, "", Duration.ofHours(1)));
            long start = System.nanoTime();
            assertThat(outbox.enqueue(verification("https://x.org/verify-email?token=a"))).isTrue();
            assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(2));
            assertThat(mailer.sent).isEmpty();
            assertThat(stored()).as("enregistré avant l'envoi").isNotNull();

            mailer.release.countDown();
            background.shutdown();
            assertThat(background.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
            assertThat(mailer.sent).containsExactly("verify:" + TO + ":https://x.org/verify-email?token=a");
            assertThat(stored()).as("supprimé une fois remis").isNull();
        } finally {
            background.shutdownNow();
        }
    }

    @Test
    void aFailedEmailIsRetriedWithAGrowingDelayThenAbandoned() {
        EmailOutbox outbox = outbox(3);
        mailer.failures = 5;

        outbox.enqueue(verification("l1"));
        assertThat(stored().getAttempts()).isEqualTo(1);
        assertThat(stored().getNextAttemptAt()).isEqualTo(NOW.plus(Duration.ofMinutes(1)));
        assertThat(stored().getLastError()).contains("SMTP down");
        assertThat(outbox.deliverDue()).as("pas encore dû").isZero();
        assertThat(mailer.calls.get()).isEqualTo(1);

        clock.advance(Duration.ofMinutes(1));
        assertThat(outbox.deliverDue()).isZero();
        assertThat(stored().getAttempts()).isEqualTo(2);
        assertThat(stored().getNextAttemptAt()).isEqualTo(clock.instant().plus(Duration.ofMinutes(2)));

        clock.advance(Duration.ofMinutes(2));
        outbox.deliverDue();
        assertThat(stored()).as("abandonné après 3 tentatives").isNull();
        assertThat(mailer.calls.get()).isEqualTo(3);
        assertThat(mailer.sent).isEmpty();
        assertThat(metric(MailAlerts.ABANDONED_METRIC, EmailKind.VERIFICATION)).isEqualTo(1);
    }

    @Test
    void aTransientFailureIsDeliveredOnTheNextAttempt() {
        EmailOutbox outbox = outbox(6);
        mailer.failures = 1;
        outbox.enqueue(verification("l1"));

        clock.advance(Duration.ofMinutes(1));
        assertThat(outbox.deliverDue()).isEqualTo(1);
        assertThat(mailer.sent).containsExactly("verify:" + TO + ":l1");
        assertThat(stored()).isNull();
        assertThat(outbox.deliverDue()).isZero();
    }

    @Test
    void aNewLinkReplacesThePendingOneAndExpiredEmailsAreNeverSent() {
        EmailOutbox outbox = outbox(6);
        mailer.failures = 2;
        outbox.enqueue(verification("old"));
        outbox.enqueue(verification("new"));
        assertThat(mongo.count(new Query(), OutboxEmail.class)).isEqualTo(1);
        assertThat(stored().link(sealer)).isEqualTo("new");

        clock.advance(Duration.ofDays(2)); // lien expiré
        assertThat(outbox.deliverDue()).isZero();
        assertThat(outbox.deliver(stored().getId())).isFalse();
        assertThat(mailer.sent).isEmpty();
    }

    @Test
    void anEmailBeingSentByAnotherInstanceIsNotSentTwice() {
        EmailOutbox outbox = outbox(6);
        mailer.failures = 1;
        outbox.enqueue(verification("l1"));
        clock.advance(Duration.ofMinutes(1));
        // Autre instance : réservation en cours (bail de 2 min).
        mongo.updateFirst(Query.query(org.springframework.data.mongodb.core.query.Criteria.where("_id")
                        .is(stored().getId())),
                new org.springframework.data.mongodb.core.query.Update().set("claim", "other")
                        .set("nextAttemptAt", clock.instant().plus(Duration.ofMinutes(2))), OutboxEmail.class);
        assertThat(outbox.deliverDue()).isZero();
        assertThat(mailer.sent).isEmpty();

        clock.advance(Duration.ofMinutes(2)); // l'autre instance est tombée : bail expiré, l'envoi est repris
        assertThat(outbox.deliverDue()).isEqualTo(1);
        assertThat(mailer.sent).hasSize(1);
    }

    @Test
    void cancelDropsEveryPendingEmailOfTheAddress() {
        EmailOutbox outbox = outbox(6);
        mailer.failures = 2;
        outbox.enqueue(verification("l1"));
        outbox.enqueue(new OutgoingEmail(EmailKind.VERIFICATION, "bob@example.com", "l2",
                NOW.plus(1, ChronoUnit.DAYS)));
        assertThat(mongo.count(new Query(), OutboxEmail.class)).isEqualTo(2);

        outbox.cancel(TO);

        assertThat(mongo.findAll(OutboxEmail.class)).extracting(OutboxEmail::getTo).containsExactly("bob@example.com");
        clock.advance(Duration.ofMinutes(1));
        assertThat(outbox.deliverDue()).isEqualTo(1);
        assertThat(mailer.sent).containsExactly("verify:bob@example.com:l2");
    }

    @Test
    void theQueueIsIndexedForPollingAndPurgedWhenLinksExpire() {
        List<String> names = mongo.getCollection("email_outbox").listIndexes()
                .map(d -> d.getString("name")).into(new ArrayList<>());
        assertThat(names).contains("ix_email_outbox_next_attempt", "ix_email_outbox_to", "ttl_email_outbox");
    }

    @Test
    void retryDelayDoubles() {
        EmailOutbox outbox = outbox(6);
        assertThat(outbox.retryDelay(1)).isEqualTo(Duration.ofMinutes(1));
        assertThat(outbox.retryDelay(2)).isEqualTo(Duration.ofMinutes(2));
        assertThat(outbox.retryDelay(5)).isEqualTo(Duration.ofMinutes(16));
    }

    // --- Story #90 ------------------------------------------------------------------------------------------

    @Test
    void theLinkIsNeverStoredInClearAndIsDecryptedOnlyToSendIt() {
        EmailOutbox outbox = outbox(6);
        mailer.failures = 1; // reste en file
        String link = "https://x.org/verify-email?token=SECRET-TOKEN-123";
        outbox.enqueue(verification(link));

        org.bson.Document raw = mongo.getCollection("email_outbox").find().first();
        assertThat(raw.toJson()).doesNotContain("SECRET-TOKEN-123").doesNotContain("verify-email");
        assertThat(raw).doesNotContainKey("link").containsKey("sealedLink");

        clock.advance(Duration.ofMinutes(1));
        assertThat(outbox.deliverDue()).isEqualTo(1);
        assertThat(mailer.sent).containsExactly("verify:" + TO + ":" + link);
    }

    @Test
    void aLinkSealedWithAnotherKeyIsAbandonedAndReported() {
        mailer.failures = 1;
        outbox(6).enqueue(verification("l1"));
        EmailOutbox otherKey = new EmailOutbox(mongo, mailer, clock, 6, Duration.ofMinutes(1), Duration.ofMinutes(2),
                new SyncTaskExecutor(), LinkSealer.random(), MailVolumeLimiter.UNLIMITED,
                new MailAlerts(mongo, clock, meters, "ops@example.com", Duration.ofHours(1)));
        clock.advance(Duration.ofMinutes(1));

        assertThat(otherKey.deliverDue()).as("seule l'alerte est remise").isEqualTo(0);
        assertThat(mailer.sent).singleElement().asString().startsWith("alert:ops@example.com:");
        assertThat(stored()).isNull();
        assertThat(metric(MailAlerts.ABANDONED_METRIC, EmailKind.VERIFICATION)).isEqualTo(1);
    }

    @Test
    void anAbandonedEmailAlertsTheOperatorOncePerInterval() {
        EmailOutbox outbox = outbox(1, MailVolumeLimiter.UNLIMITED, "ops@example.com");
        mailer.failures = 2;
        outbox.enqueue(verification("l1"));
        outbox.enqueue(new OutgoingEmail(EmailKind.VERIFICATION, "bob@example.com", "l2", NOW.plus(1, ChronoUnit.DAYS)));

        assertThat(metric(MailAlerts.ABANDONED_METRIC, EmailKind.VERIFICATION)).isEqualTo(2);
        assertThat(mailer.sent).as("une seule alerte pour les deux abandons")
                .containsExactly("alert:ops@example.com:An email could not be delivered and has been abandoned.");
        assertThat(mongo.count(new Query(), OutboxEmail.class)).isZero();

        clock.advance(Duration.ofHours(1));
        mailer.failures = 1;
        outbox.enqueue(verification("l3"));
        assertThat(mailer.sent).as("nouvel intervalle : nouvelle alerte").hasSize(2);
    }

    @Test
    void anAbandonedAlertDoesNotTriggerAnotherAlert() {
        EmailOutbox outbox = outbox(1, MailVolumeLimiter.UNLIMITED, "ops@example.com");
        mailer.failures = 5;
        mailer.alertFailures = 5;
        outbox.enqueue(verification("l1")); // abandonné -> alerte mise en file -> abandonnée à son tour (SMTP KO)

        assertThat(metric(MailAlerts.ABANDONED_METRIC, EmailKind.VERIFICATION)).isEqualTo(1);
        assertThat(metric(MailAlerts.ABANDONED_METRIC, EmailKind.OPERATOR_ALERT)).isEqualTo(1);
        assertThat(mailer.sent).isEmpty();
        assertThat(mongo.count(new Query(), OutboxEmail.class)).isZero();
    }

    @Test
    void theGlobalVolumeLimitRefusesEmailsBeyondTheCapWhateverTheirOrigin() {
        MailVolumeLimiter limit = new MailVolumeLimiter(mongo, clock, 3, Duration.ofHours(1));
        EmailOutbox outbox = outbox(6, limit, "ops@example.com");
        for (int i = 0; i < 3; i++) {
            assertThat(outbox.enqueue(new OutgoingEmail(EmailKind.VERIFICATION, "u" + i + "@example.com", "l" + i,
                    NOW.plus(1, ChronoUnit.DAYS)))).isTrue();
        }
        assertThat(outbox.enqueue(new OutgoingEmail(EmailKind.ACCOUNT_EXISTS, "u9@example.com", "login",
                NOW.plus(1, ChronoUnit.DAYS)))).as("plafond atteint").isFalse();
        assertThat(outbox.enqueue(verification("l4"))).isFalse();

        assertThat(mailer.sent).hasSize(4).last().asString()
                .startsWith("alert:ops@example.com:The global email limit has been reached: 3 emails per PT1H");
        assertThat(metric(MailAlerts.REJECTED_METRIC, EmailKind.ACCOUNT_EXISTS)).isEqualTo(1);
        assertThat(metric(MailAlerts.REJECTED_METRIC, EmailKind.VERIFICATION)).isEqualTo(1);

        clock.advance(Duration.ofHours(1)); // fenêtre suivante
        assertThat(outbox.enqueue(verification("l5"))).isTrue();
    }

    @Test
    void theVolumeCounterIsSharedBetweenInstances() {
        MailVolumeLimiter a = new MailVolumeLimiter(mongo, clock, 2, Duration.ofHours(1));
        MailVolumeLimiter b = new MailVolumeLimiter(mongo, clock, 2, Duration.ofHours(1));
        assertThat(a.tryAcquire()).isTrue();
        assertThat(b.tryAcquire()).isTrue();
        assertThat(a.tryAcquire()).isFalse();
        assertThat(b.tryAcquire()).isFalse();
        assertThat(MailVolumeLimiter.UNLIMITED.tryAcquire()).isTrue();
        assertThat(a.windowStart(Instant.parse("2026-12-01T10:59:59Z"))).isEqualTo(Instant.parse("2026-12-01T10:00:00Z"));
        List<String> names = mongo.getCollection("email_volume").listIndexes()
                .map(d -> d.getString("name")).into(new ArrayList<>());
        assertThat(names).contains("ttl_email_volume");
    }

    @Test
    void clearLinksQueuedBeforeEncryptionAreNeverSentAndDeletedAtStartup() {
        // Migration 006 retirée : plus besoin qu'elle soit inscrite au journal de chaque environnement.
        var raw = mongo.getCollection("email_outbox");
        String id = OutboxEmail.key(EmailKind.VERIFICATION, TO);
        raw.insertOne(new org.bson.Document("_id", id).append("kind", "VERIFICATION").append("to", TO)
                .append("link", "https://x.org/verify-email?token=OLD").append("attempts", 0)
                .append("createdAt", java.util.Date.from(NOW)).append("nextAttemptAt", java.util.Date.from(NOW))
                .append("expiresAt", java.util.Date.from(NOW.plus(1, ChronoUnit.DAYS))));
        mailer.failures = 1; // email chiffré resté en file (nouvel essai plus tard)
        outbox(6).enqueue(new OutgoingEmail(EmailKind.VERIFICATION, "bob@example.com",
                "https://x.org/verify-email?token=N", NOW.plus(Duration.ofHours(1))));
        EmailOutbox outbox = outbox(6);
        assertThat(outbox.deliverDue()).as("jamais envoyé tant qu'il est en clair").isZero();

        UnsealedOutboxPurge purge = new UnsealedOutboxPurge(mongo);
        assertThat(purge.purge()).isEqualTo(1);
        assertThat(purge.purge()).isZero();
        assertThat(raw.find(new org.bson.Document("_id", id)).first()).isNull();
        assertThat(raw.countDocuments()).as("emails chiffrés conservés").isEqualTo(1);
        assertThat(raw.find().first()).doesNotContainKey("link").containsKey("sealedLink");
        assertThat(mailer.sent).isEmpty();
    }
}
