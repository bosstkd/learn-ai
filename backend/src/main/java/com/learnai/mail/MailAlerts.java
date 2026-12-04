package com.learnai.mail;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.Optional;
import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Signalement des emails perdus à l'exploitant :
 * <ul>
 *   <li>métriques Micrometer {@code learnai.mail.abandoned} (tag {@code kind}) et {@code learnai.mail.rejected}
 *   (plafond global atteint), consultables sur {@code /actuator/metrics/<nom>} depuis le conteneur backend ;</li>
 *   <li>email d'alerte à {@code MAIL_ALERT_TO} (vide = pas d'email), au plus un par motif et par
 *   {@code MAIL_ALERT_INTERVAL} pour toutes les instances (collection {@code mail_alerts}) ; mis en file comme les
 *   autres emails (hors plafond global). Une alerte elle-même abandonnée n'en déclenche pas d'autre par email ;</li>
 *   <li>canal INDÉPENDANT du SMTP : webhook {@code MAIL_ALERT_WEBHOOK_URL} ({@link AlertWebhook}), mêmes motifs et
 *   même regroupement que l'email, plus le motif {@code alert-abandoned} (l'email d'alerte lui-même n'a pas pu
 *   partir : SMTP probablement en panne). Alerte inscrite dans une file durable ({@link AlertWebhookOutbox}) :
 *   webhook injoignable => nouvelles tentatives, rien n'est perdu.</li>
 * </ul>
 */
@Component
public class MailAlerts {

    public static final String ABANDONED_METRIC = "learnai.mail.abandoned";
    public static final String REJECTED_METRIC = "learnai.mail.rejected";
    static final String COLLECTION = "mail_alerts";

    private static final Logger LOG = LoggerFactory.getLogger(MailAlerts.class);

    private final MongoTemplate mongo;
    private final Clock clock;
    private final MeterRegistry meters;
    private final String alertTo;
    private final Duration interval;
    private final AlertWebhook webhook;
    private final AlertWebhookOutbox webhooks;

    @Autowired
    public MailAlerts(MongoTemplate mongo, Clock clock, ObjectProvider<MeterRegistry> meters,
                      @Value("${app.mail.alert.to:}") String alertTo,
                      @Value("${app.mail.alert.interval:PT1H}") Duration interval,
                      @Value("${app.mail.alert.webhook-url:}") String webhookUrl,
                      @Value("${app.mail.alert.webhook-timeout:PT10S}") Duration webhookTimeout,
                      @Value("${app.mail.alert.webhook-max-attempts:8}") int webhookMaxAttempts,
                      @Value("${app.mail.alert.webhook-retry-delay:PT1M}") Duration webhookRetryDelay) {
        this(mongo, clock, meters.getIfAvailable(SimpleMeterRegistry::new), alertTo, interval,
                AlertWebhook.of(webhookUrl, webhookTimeout, clock), webhookMaxAttempts, webhookRetryDelay,
                webhookTimeout);
    }

    /** Sans webhook. */
    public MailAlerts(MongoTemplate mongo, Clock clock, MeterRegistry meters, String alertTo, Duration interval) {
        this(mongo, clock, meters, alertTo, interval, AlertWebhook.NONE);
    }

    /** Webhook avec les nouvelles tentatives par défaut (8 tentatives, PT1M doublé). */
    public MailAlerts(MongoTemplate mongo, Clock clock, MeterRegistry meters, String alertTo, Duration interval,
                      AlertWebhook webhook) {
        this(mongo, clock, meters, alertTo, interval, webhook, 8, Duration.ofMinutes(1), Duration.ofSeconds(10));
    }

    public MailAlerts(MongoTemplate mongo, Clock clock, MeterRegistry meters, String alertTo, Duration interval,
                      AlertWebhook webhook, int webhookMaxAttempts, Duration webhookRetryDelay,
                      Duration webhookTimeout) {
        if (interval.isNegative()) {
            throw new IllegalStateException("MAIL_ALERT_INTERVAL must be >= 0.");
        }
        this.mongo = mongo;
        this.clock = clock;
        this.meters = meters;
        this.alertTo = alertTo == null ? "" : alertTo.trim();
        this.interval = interval;
        this.webhook = webhook;
        this.webhooks = new AlertWebhookOutbox(mongo.getCollection(AlertWebhookOutbox.COLLECTION), webhook, clock,
                meters, webhookMaxAttempts, webhookRetryDelay, webhookTimeout);
        if (this.alertTo.isEmpty() && !webhook.configured()) {
            LOG.info("Neither MAIL_ALERT_TO nor MAIL_ALERT_WEBHOOK_URL is set: lost emails are reported by the "
                    + "metrics {} and {} and the log only.", ABANDONED_METRIC, REJECTED_METRIC);
        } else if (!webhook.configured()) {
            LOG.warn("MAIL_ALERT_WEBHOOK_URL is not set: operator alerts use the same SMTP server as the emails "
                    + "they report; if it is down, the alert is lost too (metrics and log only).");
        }
    }

    /** Email abandonné après sa dernière tentative ; @return l'alerte à mettre en file, le cas échéant */
    public Optional<OutgoingEmail> abandoned(EmailKind kind, String to, int attempts, String error) {
        abandonedCounter(kind).increment();
        LOG.error("Email {} to {} abandoned after {} failed attempt(s): {}", kind, OperatorAlertEmail.mask(to),
                attempts, error);
        if (kind == EmailKind.OPERATOR_ALERT) {
            // Pas d'email pour une alerte perdue (même SMTP) : le webhook seul, s'il est configuré.
            if (webhook.configured() && claimAlert("alert-abandoned")) {
                webhooks.send("alert-abandoned", OperatorAlertEmail.alertAbandoned(attempts, error));
            }
            return Optional.empty();
        }
        return alert("abandoned", OperatorAlertEmail.abandoned(kind, to, attempts, error));
    }

    /** Email refusé par le plafond global ; @return l'alerte à mettre en file, le cas échéant */
    public Optional<OutgoingEmail> rejected(EmailKind kind, long max, Duration window) {
        rejectedCounter(kind).increment();
        LOG.warn("Global email limit reached ({} per {}): email {} refused.", max, window, kind);
        return alert("volume-limit", OperatorAlertEmail.volumeLimitReached(max, window.toString()));
    }

    /** Nouvelles tentatives des alertes que le webhook n'a pas encore acceptées (toutes instances). */
    @Scheduled(initialDelayString = "${app.mail.alert.webhook-poll-interval:PT30S}",
            fixedDelayString = "${app.mail.alert.webhook-poll-interval:PT30S}")
    public int retryWebhookAlerts() {
        return webhooks.deliverDue();
    }

    public AlertWebhookOutbox webhookOutbox() {
        return webhooks;
    }

    public Counter abandonedCounter(EmailKind kind) {
        return Counter.builder(ABANDONED_METRIC).description("Emails abandoned after the last delivery attempt")
                .tag("kind", kind.name()).register(meters);
    }

    public Counter rejectedCounter(EmailKind kind) {
        return Counter.builder(REJECTED_METRIC).description("Emails refused by the global volume limit")
                .tag("kind", kind.name()).register(meters);
    }

    /** Alerte d'un autre motif (ex. inscriptions suspendues) ; @return l'email d'alerte à mettre en file */
    public Optional<OutgoingEmail> operator(String reason, String text) {
        return alert(reason, text);
    }

    private Optional<OutgoingEmail> alert(String reason, String text) {
        if ((alertTo.isEmpty() && !webhook.configured()) || !claimAlert(reason)) {
            return Optional.empty();
        }
        webhooks.send(reason, text);
        if (alertTo.isEmpty()) {
            return Optional.empty();
        }
        Instant now = clock.instant();
        return Optional.of(new OutgoingEmail(EmailKind.OPERATOR_ALERT, alertTo, text, now.plus(Duration.ofDays(1))));
    }

    /** Réserve l'envoi d'une alerte de ce motif (une par intervalle, toutes instances). */
    boolean claimAlert(String reason) {
        Instant now = clock.instant();
        try {
            mongo.insert(new Document("_id", reason).append("lastAlertAt", Date.from(now)), COLLECTION);
            return true;
        } catch (DuplicateKeyException e) {
            return mongo.updateFirst(
                    Query.query(Criteria.where("_id").is(reason).and("lastAlertAt").lte(Date.from(now.minus(interval)))),
                    new Update().set("lastAlertAt", Date.from(now)), COLLECTION).getModifiedCount() > 0;
        } catch (RuntimeException e) {
            LOG.warn("Operator alert '{}' could not be recorded: {}", reason, e.getMessage());
            return false;
        }
    }
}
