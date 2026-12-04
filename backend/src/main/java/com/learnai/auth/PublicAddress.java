package com.learnai.auth;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.util.Date;
import java.util.Locale;
import java.util.Optional;
import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;

/**
 * Adresse publique de l'interface utilisée dans les liens des emails (story #96).
 * <p>
 * {@code APP_PUBLIC_URL} (configurée, URL absolue obligatoire) peut être REMPLACÉE en ligne par un administrateur
 * (écran « Admin », {@code PUT /api/admin/public-url}) : l'écran propose l'adresse sous laquelle l'administrateur
 * consulte réellement l'application (celle de son navigateur). Ainsi un environnement de test déployé sans
 * {@code APP_PUBLIC_URL} (liens vers localhost) a des liens cliquables dès qu'un administrateur l'a confirmée une
 * fois, sans redéploiement. Valeur gardée dans {@code app_settings} {@code {_id: "public-url", url, setBy, setAt}},
 * relue à chaque email (rare) ; lecture impossible => adresse configurée. Jamais déduite d'une requête anonyme
 * (en-tête Host / Origin falsifiables : empoisonnement des liens de réinitialisation).
 */
@Component
public class PublicAddress {

    public static final String COLLECTION = "app_settings";
    public static final String ID = "public-url";

    /** Adresse enregistrée par un administrateur. */
    public record Stored(String url, String setBy, Instant setAt) {
    }

    /** Vue d'administration. */
    public record View(String configured, boolean configuredLocalOnly, Stored stored, String effective,
                       boolean effectiveLocalOnly) {
    }

    private static final Logger LOG = LoggerFactory.getLogger(PublicAddress.class);

    private final MongoTemplate mongo;
    private final Clock clock;
    private final String configured;

    @Autowired
    public PublicAddress(MongoTemplate mongo, Clock clock, @Value("${app.verification.public-url}") String configured) {
        this.mongo = mongo;
        this.clock = clock;
        this.configured = parse(configured).orElseThrow(() -> new IllegalStateException(
                "APP_PUBLIC_URL must be an absolute URL (https://your-domain/prefix/), got '" + configured
                        + "': links in emails must not depend on the Host header of the request."));
        if (isLocalOnly(this.configured) && mongo != null) {
            LOG.warn("APP_PUBLIC_URL ({}) points to this machine: the links in the emails only open here; elsewhere "
                    + "users paste the code copied in the email. Set APP_PUBLIC_URL, or let an administrator confirm "
                    + "the public address on the Admin screen.", this.configured);
        }
    }

    /** Adresse fixe, sans réglage en ligne (tests unitaires). */
    public static PublicAddress fixed(String url) {
        return new PublicAddress(null, Clock.systemUTC(), url);
    }

    public String configured() {
        return configured;
    }

    /** Adresse des liens : celle d'un administrateur si enregistrée, sinon {@code APP_PUBLIC_URL}. */
    public String current() {
        return stored().map(Stored::url).orElse(configured);
    }

    public Optional<Stored> stored() {
        if (mongo == null) {
            return Optional.empty();
        }
        try {
            Document doc = mongo.getCollection(COLLECTION).find(new Document("_id", ID)).first();
            if (doc == null) {
                return Optional.empty();
            }
            Optional<String> url = parse(doc.getString("url"));
            if (url.isEmpty()) {
                LOG.warn("Ignoring the invalid public address stored in {}.", COLLECTION);
                return Optional.empty();
            }
            Date at = doc.getDate("setAt");
            return Optional.of(new Stored(url.get(), doc.getString("setBy"), at == null ? null : at.toInstant()));
        } catch (RuntimeException e) {
            LOG.warn("Public address setting unreadable, using APP_PUBLIC_URL: {}", e.getMessage());
            return Optional.empty();
        }
    }

    public View view() {
        Optional<Stored> stored = stored();
        String effective = stored.map(Stored::url).orElse(configured);
        return new View(configured, isLocalOnly(configured), stored.orElse(null), effective, isLocalOnly(effective));
    }

    /** @throws InvalidPublicAddressException si l'adresse n'est pas une URL http(s) absolue sans requête */
    public View set(String url, String setBy) {
        String normalized = parse(url).orElseThrow(InvalidPublicAddressException::new);
        Instant now = clock.instant();
        mongo.getCollection(COLLECTION).replaceOne(new Document("_id", ID),
                new Document("_id", ID).append("url", normalized).append("setBy", setBy).append("setAt", Date.from(now)),
                new com.mongodb.client.model.ReplaceOptions().upsert(true));
        LOG.info("Public address of the email links set to {} by an administrator.", normalized);
        return view();
    }

    /** Retour à {@code APP_PUBLIC_URL}. */
    public View reset() {
        mongo.getCollection(COLLECTION).deleteOne(new Document("_id", ID));
        return view();
    }

    /**
     * URL http(s) absolue avec hôte, sans identifiants, requête ni fragment ; terminée par « / » (pur).
     */
    public static Optional<String> parse(String url) {
        if (url == null || url.isBlank() || url.length() > 500) {
            return Optional.empty();
        }
        String base = url.trim();
        base = base.endsWith("/") ? base : base + "/";
        URI uri;
        try {
            uri = URI.create(base);
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!(scheme.equals("http") || scheme.equals("https")) || uri.getHost() == null
                || uri.getRawUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null) {
            return Optional.empty();
        }
        return Optional.of(base);
    }

    /** Hôte de boucle locale ({@code localhost}, {@code 127.x}, {@code [::1]}) : lien inutilisable ailleurs. */
    public static boolean isLocalOnly(String url) {
        String host;
        try {
            host = URI.create(url).getHost();
        } catch (IllegalArgumentException e) {
            return false;
        }
        if (host == null) {
            return false;
        }
        host = host.toLowerCase(Locale.ROOT);
        return host.equals("localhost") || host.endsWith(".localhost") || host.startsWith("127.")
                || host.equals("[::1]") || host.equals("::1");
    }
}
