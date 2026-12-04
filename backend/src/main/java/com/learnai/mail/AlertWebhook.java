package com.learnai.mail;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Canal d'alerte à l'exploitant INDÉPENDANT du serveur SMTP ({@code MAIL_ALERT_WEBHOOK_URL}) : POST JSON
 * {@code {"text", "reason", "service", "at"}} (champ {@code text} compris par les webhooks entrants Slack,
 * Mattermost, Rocket.Chat, ntfy…). Envoi asynchrone (la requête HTTP qui déclenche l'alerte n'attend pas), délai
 * {@code MAIL_ALERT_WEBHOOK_TIMEOUT} ; un échec (réseau, statut non 2xx) est journalisé ; les nouvelles tentatives
 * sont faites par la file durable {@link AlertWebhookOutbox}. L'URL (qui contient souvent un secret) n'est jamais journalisée.
 */
public class AlertWebhook {

    /** Aucun webhook configuré. */
    public static final AlertWebhook NONE = new AlertWebhook();

    private static final Logger LOG = LoggerFactory.getLogger(AlertWebhook.class);

    private final URI url;
    private final Duration timeout;
    private final Clock clock;
    private final HttpClient client;

    private AlertWebhook() {
        this.url = null;
        this.timeout = Duration.ZERO;
        this.clock = Clock.systemUTC();
        this.client = null;
    }

    public AlertWebhook(URI url, Duration timeout, Clock clock) {
        this.url = url;
        this.timeout = timeout;
        this.clock = clock;
        this.client = HttpClient.newBuilder().connectTimeout(timeout).followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    /** {@code MAIL_ALERT_WEBHOOK_URL} vide => {@link #NONE} ; sinon URL absolue http(s) exigée (démarrage refusé). */
    public static AlertWebhook of(String url, Duration timeout, Clock clock) {
        if (url == null || url.isBlank()) {
            return NONE;
        }
        if (timeout.isNegative() || timeout.isZero()) {
            throw new IllegalStateException("MAIL_ALERT_WEBHOOK_TIMEOUT must be > 0.");
        }
        URI uri;
        try {
            uri = URI.create(url.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("MAIL_ALERT_WEBHOOK_URL is not a valid URL.");
        }
        if (uri.getHost() == null || !("http".equals(uri.getScheme()) || "https".equals(uri.getScheme()))) {
            throw new IllegalStateException("MAIL_ALERT_WEBHOOK_URL must be an absolute http(s):// URL.");
        }
        return new AlertWebhook(uri, timeout, clock);
    }

    public boolean configured() {
        return url != null;
    }

    /** Corps JSON (pur). */
    static String payload(String reason, String text, String at) {
        return "{\"text\":" + json("[learn AI] " + text) + ",\"reason\":" + json(reason)
                + ",\"service\":\"learn AI\",\"at\":" + json(at) + "}";
    }

    /**
     * Envoie l'alerte sans attendre la réponse.
     *
     * @return {@code true} une fois le webhook accepté (2xx), {@code false} en cas d'échec ou si non configuré
     */
    public CompletableFuture<Boolean> post(String reason, String text) {
        return post(reason, text, clock.instant().toString());
    }

    /** Envoi d'une alerte datée {@code at} (heure de l'alerte, conservée d'une tentative à l'autre). */
    public CompletableFuture<Boolean> post(String reason, String text, String at) {
        if (!configured()) {
            return CompletableFuture.completedFuture(false);
        }
        HttpRequest request;
        try {
            request = HttpRequest.newBuilder(url).timeout(timeout).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(payload(reason, text, at)))
                    .build();
        } catch (IllegalArgumentException e) {
            LOG.error("Operator alert '{}' not sent to the webhook: invalid request.", reason);
            return CompletableFuture.completedFuture(false);
        }
        return client.sendAsync(request, HttpResponse.BodyHandlers.discarding()).handle((response, error) -> {
            if (error != null) {
                LOG.warn("Operator alert '{}' could not be sent to the webhook (MAIL_ALERT_WEBHOOK_URL): {}", reason,
                        error.toString());
                return false;
            }
            if (response.statusCode() / 100 != 2) {
                LOG.warn("Operator alert '{}' refused by the webhook (MAIL_ALERT_WEBHOOK_URL): HTTP {}", reason,
                        response.statusCode());
                return false;
            }
            return true;
        });
    }

    static String json(String value) {
        StringBuilder out = new StringBuilder("\"");
        for (char c : value.toCharArray()) {
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        return out.append('"').toString();
    }
}
