package com.learnai.mail;

import static org.assertj.core.api.Assertions.assertThat;

import com.learnai.support.InMemoryMongo;
import com.learnai.support.MutableClock;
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
    }

    /** Facteur d'envoi scripté : échoue {@code failures} fois, peut bloquer jusqu'à {@code release}. */
    static class ScriptedMailer implements VerificationMailer {
        final List<String> sent = new ArrayList<>();
        final AtomicInteger calls = new AtomicInteger();
        volatile int failures;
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
        public void sendAccountExists(String to, String signInLink) {
            calls.incrementAndGet();
            synchronized (sent) {
                sent.add("notice:" + to + ":" + signInLink);
            }
        }
    }

    private EmailOutbox outbox(int maxAttempts) {
        return new EmailOutbox(mongo, mailer, clock, maxAttempts, Duration.ofMinutes(1), Duration.ofMinutes(2),
                new SyncTaskExecutor());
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
                    Duration.ofMinutes(2), background);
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
        assertThat(stored().getLink()).isEqualTo("new");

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
}
