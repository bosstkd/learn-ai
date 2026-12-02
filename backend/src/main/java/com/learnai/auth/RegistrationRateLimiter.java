package com.learnai.auth;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

/**
 * Limitation de débit, par adresse IP, des requêtes qui déclenchent un email : {@code POST /api/auth/register} et
 * {@code POST /api/auth/resend-verification} partagent un même compteur : au plus {@code maxAttempts} requêtes
 * (10 par défaut) par fenêtre fixe {@code window} (1 heure par défaut), réussies ou non (une inscription avec un
 * email existant compte aussi : elle limite les avis envoyés à son titulaire).
 * Compteur partagé entre instances (MongoDB, incrément atomique).
 * <p>
 * Adresse PARTAGÉE ({@link ClientAddress#shared()} : proxy de confiance sans X-Forwarded-For, tous les visiteurs
 * arrivent avec l'adresse du proxy) : compteur distinct ({@code shared|ip}) avec la limite
 * {@code REGISTER_SHARED_MAX_ATTEMPTS} (200 par défaut) au lieu de bloquer tout le monde après 10 requêtes ; la
 * preuve de travail adaptative reste le frein principal.
 */
@Service
public class RegistrationRateLimiter {

    private final MongoTemplate mongo;
    private final Clock clock;
    private final int maxAttempts;
    private final int sharedMaxAttempts;
    private final Duration window;

    public RegistrationRateLimiter(MongoTemplate mongo, Clock clock, int maxAttempts, Duration window) {
        this(mongo, clock, maxAttempts, window, maxAttempts);
    }

    @Autowired
    public RegistrationRateLimiter(MongoTemplate mongo, Clock clock,
                                   @Value("${app.registration.max-attempts:10}") int maxAttempts,
                                   @Value("${app.registration.window:PT1H}") Duration window,
                                   @Value("${app.registration.shared-max-attempts:200}") int sharedMaxAttempts) {
        if (maxAttempts < 1 || sharedMaxAttempts < 1 || window.isNegative() || window.isZero()) {
            throw new IllegalStateException("REGISTER_MAX_ATTEMPTS, REGISTER_SHARED_MAX_ATTEMPTS and "
                    + "REGISTER_RATE_WINDOW must be positive.");
        }
        this.mongo = mongo;
        this.clock = clock;
        this.maxAttempts = maxAttempts;
        this.sharedMaxAttempts = sharedMaxAttempts;
        this.window = window;
    }

    /** Compte une tentative pour cette adresse (non partagée). */
    public void acquire(String clientKey) {
        acquire(ClientAddress.of(clientKey));
    }

    /** Compte une tentative pour ce client ; lève {@link RegistrationRateLimitedException} au-delà de la limite. */
    public void acquire(ClientAddress client) {
        Instant now = Instant.now(clock);
        String clientKey = client.shared() ? "shared|" + client.ip() : client.ip();
        int limit = client.shared() ? sharedMaxAttempts : maxAttempts;
        RegistrationAttempt attempt = increment(clientKey, now);
        if (attempt.getCount() > limit) {
            Duration remaining = Duration.between(now, attempt.getExpiresAt());
            throw new RegistrationRateLimitedException(remaining.isNegative() ? Duration.ZERO : remaining);
        }
    }

    private RegistrationAttempt increment(String clientKey, Instant now) {
        // Fenêtre écoulée (l'index TTL ne passe qu'environ toutes les minutes) : on repart de zéro.
        mongo.remove(Query.query(Criteria.where("_id").is(clientKey).and("expiresAt").lte(now)),
                RegistrationAttempt.class);
        Query query = Query.query(Criteria.where("_id").is(clientKey));
        Update update = new Update().inc("count", 1).setOnInsert("expiresAt", now.plus(window));
        FindAndModifyOptions options = FindAndModifyOptions.options().upsert(true).returnNew(true);
        try {
            return mongo.findAndModify(query, update, options, RegistrationAttempt.class);
        } catch (DuplicateKeyException e) {
            // Deux premières tentatives simultanées : l'une a créé le document, l'autre l'incrémente.
            return mongo.findAndModify(query, update, options, RegistrationAttempt.class);
        }
    }
}
