package com.learnai.mail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.learnai.support.InMemoryMongo;
import com.learnai.support.MutableClock;
import com.sun.net.httpserver.HttpServer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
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
 * Dette « alerte exploitant dépendante du même serveur SMTP » : le webhook {@code MAIL_ALERT_WEBHOOK_URL} prévient
 * l'exploitant même quand le serveur SMTP est en panne (vrai serveur HTTP local).
 */
@SpringBootTest
class AlertWebhookIntegrationTest {

    private static final Instant NOW = Instant.parse("2026-12-01T10:00:00Z");
    private static final String TO = "ada@example.com";

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        InMemoryMongo.register(registry);
    }

    @Autowired
    private MongoTemplate mongo;

    private final MutableClock clock = new MutableClock(NOW);
    private final EmailOutboxIntegrationTest.ScriptedMailer mailer = new EmailOutboxIntegrationTest.ScriptedMailer();
    private final BlockingQueue<String> received = new LinkedBlockingQueue<>();
    private volatile int status = 204;
    private HttpServer server;

    @BeforeEach
    void start() throws IOException {
        mongo.remove(new Query(), OutboxEmail.class);
        mongo.getCollection(MailAlerts.COLLECTION).deleteMany(new org.bson.Document());
        mongo.getCollection(AlertWebhookOutbox.COLLECTION).deleteMany(new org.bson.Document());
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        serve();
    }

    private void serve() {
        server.createContext("/hook", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            received.add(exchange.getRequestMethod() + " " + exchange.getRequestHeaders().getFirst("Content-Type")
                    + " " + body);
            exchange.sendResponseHeaders(status, -1);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/hook";
    }

    private AlertWebhook webhook() {
        return AlertWebhook.of(url(), Duration.ofSeconds(5), clock);
    }

    private EmailOutbox outbox(String alertTo, AlertWebhook webhook, MailVolumeLimiter volume) {
        return new EmailOutbox(mongo, mailer, clock, 1, Duration.ofMinutes(1), Duration.ofMinutes(2),
                new SyncTaskExecutor(), LinkSealer.random(), volume,
                new MailAlerts(mongo, clock, new SimpleMeterRegistry(), alertTo, Duration.ofHours(1), webhook));
    }

    private String next() throws InterruptedException {
        String request = received.poll(10, TimeUnit.SECONDS);
        assertThat(request).as("webhook appelé").isNotNull();
        return request;
    }

    @Test
    void theOperatorIsWarnedThroughTheWebhookWhenTheSmtpServerIsDown() throws Exception {
        mailer.failures = 100;
        mailer.alertFailures = 100; // le même SMTP ne remet pas non plus l'alerte
        EmailOutbox outbox = outbox("ops@example.com", webhook(), MailVolumeLimiter.UNLIMITED);

        outbox.enqueue(new OutgoingEmail(EmailKind.VERIFICATION, TO, "https://x.org/verify-email?token=SECRET",
                NOW.plus(Duration.ofDays(1))));

        // Deux envois asynchrones : ordre d'arrivée non garanti.
        List<String> both = List.of(next(), next());
        String abandoned = both.stream().filter(r -> r.contains("\"reason\":\"abandoned\"")).findFirst().orElseThrow();
        String alertLost = both.stream().filter(r -> r.contains("\"reason\":\"alert-abandoned\"")).findFirst()
                .orElseThrow();
        assertThat(abandoned).startsWith("POST application/json {").contains("\"reason\":\"abandoned\"")
                .contains("\"service\":\"learn AI\"").contains("a***@example.com").doesNotContain(TO)
                .doesNotContain("SECRET").contains("\"at\":\"2026-12-01T10:00:00Z\"");
        assertThat(alertLost).contains("\"reason\":\"alert-abandoned\"").contains("SMTP");
        assertThat(mailer.sent).as("aucun email remis").isEmpty();

        // Regroupement : une seule alerte par motif et par intervalle, comme l'email.
        outbox.enqueue(new OutgoingEmail(EmailKind.VERIFICATION, "bob@example.com", "https://x.org/v?token=2",
                NOW.plus(Duration.ofDays(1))));
        assertThat(received.poll(300, TimeUnit.MILLISECONDS)).isNull();
    }

    @Test
    void theWebhookAloneIsEnoughWithoutAnAlertAddress() throws Exception {
        MailVolumeLimiter volume = new MailVolumeLimiter(mongo, clock, 0, Duration.ofHours(1)) {
            @Override
            public boolean tryAcquire() {
                return false; // plafond global atteint
            }
        };
        EmailOutbox outbox = outbox("", webhook(), volume);
        assertThat(outbox.enqueue(new OutgoingEmail(EmailKind.VERIFICATION, TO, "https://x.org/v?token=1",
                NOW.plus(Duration.ofDays(1))))).isFalse();

        assertThat(next()).contains("\"reason\":\"volume-limit\"").contains("global email limit");
        assertThat(mongo.findAll(OutboxEmail.class)).as("pas d'email d'alerte sans MAIL_ALERT_TO").isEmpty();
    }

    @Test
    void aFailingOrUnreachableWebhookIsReportedButNeverBlocks() throws Exception {
        status = 500;
        assertThat(webhook().post("abandoned", "x").get(10, TimeUnit.SECONDS)).isFalse();
        assertThat(next()).contains("\"text\":\"[learn AI] x\"");
        status = 200;
        assertThat(webhook().post("abandoned", "y").get(10, TimeUnit.SECONDS)).isTrue();

        String closed = url();
        server.stop(0);
        assertThat(AlertWebhook.of(closed, Duration.ofSeconds(2), clock).post("abandoned", "z")
                .get(10, TimeUnit.SECONDS)).isFalse();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0); // pour stop()
    }

    @Test
    void theWebhookUrlIsCheckedAtStartup() {
        assertThat(AlertWebhook.of("", Duration.ofSeconds(1), clock).configured()).isFalse();
        assertThat(AlertWebhook.of(null, Duration.ofSeconds(1), clock)).isSameAs(AlertWebhook.NONE);
        assertThat(AlertWebhook.NONE.post("r", "t").join()).isFalse();
        for (String invalid : List.of("hooks.example.org/x", "ftp://example.org/x", "/relative", "http://")) {
            assertThatThrownBy(() -> AlertWebhook.of(invalid, Duration.ofSeconds(1), clock))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("MAIL_ALERT_WEBHOOK_URL")
                    .hasMessageNotContaining(invalid);
        }
        assertThatThrownBy(() -> AlertWebhook.of("https://example.org/x", Duration.ZERO, clock))
                .isInstanceOf(IllegalStateException.class);
        assertThat(AlertWebhook.of("https://hooks.example.org/T/X", Duration.ofSeconds(1), clock).configured())
                .isTrue();
    }

    @Test
    void thePayloadIsValidJson() throws Exception {
        String payload = AlertWebhook.payload("abandoned", "line \"1\"\nback\\slash\ttab\u0001", "2026-12-01T10:00:00Z");
        var node = new com.fasterxml.jackson.databind.ObjectMapper().readTree(payload);
        assertThat(node.get("text").asText()).isEqualTo("[learn AI] line \"1\"\nback\\slash\ttab\u0001");
        assertThat(node.get("reason").asText()).isEqualTo("abandoned");
        assertThat(node.get("at").asText()).isEqualTo("2026-12-01T10:00:00Z");
        assertThat(URI.create(url()).getPort()).isPositive();
    }

    // --- Story #96 : dette « webhook d'alerte sans nouvelle tentative ». ---

    private MailAlerts alerts(AlertWebhook webhook, int maxAttempts) {
        return new MailAlerts(mongo, clock, meters, "", Duration.ofHours(1), webhook, maxAttempts,
                Duration.ofMinutes(1), Duration.ofSeconds(2));
    }

    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();

    /** Attend la fin de la tentative asynchrone : alerte en file avec {@code failures} échecs. */
    private void awaitFailures(int failures) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 10_000;
        while (System.currentTimeMillis() < deadline) {
            org.bson.Document doc = mongo.getCollection(AlertWebhookOutbox.COLLECTION).find().first();
            if (doc != null && doc.getInteger("attempts", 0) == failures && !doc.containsKey("claim")) {
                return;
            }
            Thread.sleep(20);
        }
        throw new AssertionError("alerte en file avec " + failures + " échec(s) attendue");
    }

    @Test
    void anUnreachableWebhookNoLongerLosesTheAlert() throws Exception {
        int port = server.getAddress().getPort();
        String hook = url();
        server.stop(0); // webhook injoignable au moment de l'alerte
        MailAlerts alerts = alerts(AlertWebhook.of(hook, Duration.ofSeconds(2), clock), 8);

        alerts.rejected(EmailKind.VERIFICATION, 10, Duration.ofHours(1));
        awaitFailures(1);
        assertThat(alerts.webhookOutbox().pending()).as("alerte gardée en file").isEqualTo(1);
        assertThat(alerts.retryWebhookAlerts()).as("pas encore due").isZero();

        server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0); // le webhook revient
        serve();
        clock.set(NOW.plus(Duration.ofMinutes(1)));
        assertThat(alerts.retryWebhookAlerts()).isEqualTo(1);
        assertThat(next()).contains("\"reason\":\"volume-limit\"")
                .as("heure de l'alerte, pas de la tentative").contains("\"at\":\"2026-12-01T10:00:00Z\"");
        assertThat(alerts.webhookOutbox().pending()).isZero();
        assertThat(alerts.retryWebhookAlerts()).isZero();
        assertThat(received.poll(200, TimeUnit.MILLISECONDS)).as("remise une seule fois").isNull();
    }

    @Test
    void aWebhookThatKeepsFailingIsRetriedWithBackoffThenTheAlertIsAbandonedAndCounted() throws Exception {
        status = 503;
        MailAlerts alerts = alerts(webhook(), 3);

        alerts.rejected(EmailKind.VERIFICATION, 10, Duration.ofHours(1));
        next();
        awaitFailures(1);
        clock.set(NOW.plus(Duration.ofSeconds(59)));
        assertThat(alerts.retryWebhookAlerts()).isZero();
        assertThat(received.poll(100, TimeUnit.MILLISECONDS)).isNull();

        clock.set(NOW.plus(Duration.ofMinutes(1)));
        assertThat(alerts.retryWebhookAlerts()).isZero();
        next();
        awaitFailures(2);
        clock.set(NOW.plus(Duration.ofMinutes(2))); // délai doublé : 2 min après l'échec précédent
        alerts.retryWebhookAlerts();
        assertThat(received.poll(100, TimeUnit.MILLISECONDS)).isNull();

        clock.set(NOW.plus(Duration.ofMinutes(3)));
        alerts.retryWebhookAlerts();
        next();
        assertThat(alerts.webhookOutbox().pending()).as("abandonnée après 3 tentatives").isZero();
        assertThat(meters.counter(AlertWebhookOutbox.ABANDONED_METRIC).count()).isEqualTo(1.0);
    }

    @Test
    void retryDelaysDouble() {
        assertThat(AlertWebhookOutbox.delayAfter(Duration.ofMinutes(1), 1)).isEqualTo(Duration.ofMinutes(1));
        assertThat(AlertWebhookOutbox.delayAfter(Duration.ofMinutes(1), 4)).isEqualTo(Duration.ofMinutes(8));
    }
}
