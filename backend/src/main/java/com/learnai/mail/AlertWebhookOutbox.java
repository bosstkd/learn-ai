package com.learnai.mail;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * File DURABLE des alertes envoyées au webhook (story #96) : chaque alerte est inscrite dans
 * {@code alert_webhook_outbox} AVANT le premier envoi ; un webhook injoignable ou en erreur au moment de l'alerte ne
 * la perd plus : nouvelle tentative après {@code MAIL_ALERT_WEBHOOK_RETRY_DELAY} (doublé à chaque échec) par
 * {@link #deliverDue()} (tâche planifiée de {@link MailAlerts}, toutes instances, redémarrage compris), abandon
 * après {@code MAIL_ALERT_WEBHOOK_MAX_ATTEMPTS} tentatives (ERROR + métrique {@link #ABANDONED_METRIC}). Le champ
 * {@code at} envoyé reste l'heure de l'alerte.
 * <p>
 * Plusieurs instances : chaque tentative est réservée par une écriture atomique ({@code nextAttemptAt} repoussé d'un
 * bail, {@code claim} unique) ; seul le détenteur du bail met le document à jour. MongoDB indisponible à l'inscription
 * => envoi direct sans file (comportement d'avant).
 */
public class AlertWebhookOutbox {

    public static final String COLLECTION = "alert_webhook_outbox";
    public static final String ABANDONED_METRIC = "learnai.alert.webhook.abandoned";
    private static final int MAX_PER_ROUND = 100;

    private static final Logger LOG = LoggerFactory.getLogger(AlertWebhookOutbox.class);

    private final com.mongodb.client.MongoCollection<Document> collection;
    private final AlertWebhook webhook;
    private final Clock clock;
    private final MeterRegistry meters;
    private final int maxAttempts;
    private final Duration retryDelay;
    private final Duration lease;

    public AlertWebhookOutbox(com.mongodb.client.MongoCollection<Document> collection, AlertWebhook webhook,
                              Clock clock, MeterRegistry meters, int maxAttempts, Duration retryDelay,
                              Duration timeout) {
        if (maxAttempts < 1) {
            throw new IllegalStateException("MAIL_ALERT_WEBHOOK_MAX_ATTEMPTS must be >= 1.");
        }
        if (retryDelay.isNegative() || retryDelay.isZero()) {
            throw new IllegalStateException("MAIL_ALERT_WEBHOOK_RETRY_DELAY must be > 0.");
        }
        this.collection = collection;
        this.webhook = webhook;
        this.clock = clock;
        this.meters = meters;
        this.maxAttempts = maxAttempts;
        this.retryDelay = retryDelay;
        Duration twice = timeout.multipliedBy(3);
        this.lease = twice.compareTo(Duration.ofMinutes(2)) > 0 ? twice : Duration.ofMinutes(2);
    }

    /** Délai avant la tentative suivant l'échec n° {@code failures} (>= 1) : retryDelay x 2^(failures-1) (pur). */
    static Duration delayAfter(Duration retryDelay, int failures) {
        int doublings = Math.min(Math.max(failures - 1, 0), 20);
        return retryDelay.multipliedBy(1L << doublings);
    }

    /** Inscrit l'alerte puis tente aussitôt l'envoi (asynchrone). */
    public CompletableFuture<Boolean> send(String reason, String text) {
        if (!webhook.configured()) {
            return CompletableFuture.completedFuture(false);
        }
        Instant now = clock.instant();
        String at = now.toString();
        String id = UUID.randomUUID().toString();
        String claim = UUID.randomUUID().toString();
        try {
            collection.insertOne(new Document("_id", id).append("reason", reason).append("text", text)
                    .append("at", at).append("attempts", 0).append("claim", claim)
                    .append("nextAttemptAt", Date.from(now.plus(lease))).append("createdAt", Date.from(now)));
        } catch (RuntimeException e) {
            LOG.warn("Operator alert '{}' could not be queued for the webhook (sent once, without retry): {}", reason,
                    e.getMessage());
            return webhook.post(reason, text, at);
        }
        return attempt(id, claim, reason, text, at, 0);
    }

    /** Envoie les alertes dont la tentative est due ; @return nombre d'alertes remises */
    public int deliverDue() {
        if (!webhook.configured()) {
            return 0;
        }
        List<CompletableFuture<Boolean>> sent = new ArrayList<>();
        for (int i = 0; i < MAX_PER_ROUND; i++) {
            Instant now = clock.instant();
            String claim = UUID.randomUUID().toString();
            Document doc = collection.findOneAndUpdate(
                    new Document("nextAttemptAt", new Document("$lte", Date.from(now))),
                    new Document("$set", new Document("claim", claim).append("nextAttemptAt",
                            Date.from(now.plus(lease)))));
            if (doc == null) {
                break;
            }
            sent.add(attempt(doc.getString("_id"), claim, doc.getString("reason"), doc.getString("text"),
                    doc.getString("at"), doc.getInteger("attempts", 0)));
        }
        int delivered = 0;
        for (CompletableFuture<Boolean> future : sent) {
            if (Boolean.TRUE.equals(future.join())) {
                delivered++;
            }
        }
        return delivered;
    }

    /** Alertes en attente (diagnostic et tests). */
    public long pending() {
        return collection.countDocuments();
    }

    public Counter abandonedCounter() {
        return Counter.builder(ABANDONED_METRIC).description("Operator alerts the webhook never accepted")
                .register(meters);
    }

    private CompletableFuture<Boolean> attempt(String id, String claim, String reason, String text, String at,
                                               int previousFailures) {
        return webhook.post(reason, text, at).thenApply(ok -> {
            Document mine = new Document("_id", id).append("claim", claim);
            try {
                if (ok) {
                    collection.deleteOne(mine);
                    if (previousFailures > 0) {
                        LOG.info("Operator alert '{}' delivered to the webhook after {} failed attempt(s).", reason,
                                previousFailures);
                    }
                    return true;
                }
                int failures = previousFailures + 1;
                if (failures >= maxAttempts) {
                    if (collection.deleteOne(mine).getDeletedCount() > 0) {
                        abandonedCounter().increment();
                        LOG.error("Operator alert '{}' abandoned after {} failed webhook attempt(s): it remains in "
                                + "this log and the metrics only.", reason, failures);
                    }
                    return false;
                }
                Instant next = clock.instant().plus(delayAfter(retryDelay, failures));
                collection.updateOne(mine, new Document("$set", new Document("attempts", failures)
                        .append("nextAttemptAt", Date.from(next))).append("$unset", new Document("claim", "")));
                LOG.warn("Operator alert '{}' not accepted by the webhook (attempt {}/{}): next attempt at {}.",
                        reason, failures, maxAttempts, next);
            } catch (RuntimeException e) {
                LOG.warn("Webhook alert '{}' state could not be updated: {}", reason, e.getMessage());
            }
            return false;
        });
    }
}
