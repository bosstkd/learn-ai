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
 * arrivent avec l'adresse du proxy) : deux compteurs. Par NAVIGATEUR ({@code shared|}{@link ClientAddress#addressKey()},
 * cookie visiteur ; toutes les requêtes sans cookie partagent {@code |v|none}) avec la limite ordinaire
 * {@code REGISTER_MAX_ATTEMPTS} : un visiteur ne consomme pas la limite des autres ; puis plafond de l'adresse
 * entière ({@code shared|ip}, {@code REGISTER_SHARED_MAX_ATTEMPTS}, 200 par défaut) contre un client qui jette ses
 * cookies. Une requête refusée par son compteur de navigateur n'entame pas le plafond commun.
 * <p>
 * NOUVEAUX visiteurs (story #105 : cookie valide pas encore mûr, {@link ClientAddress#newVisitor()}) : compteur
 * commun {@code |v|new} doté de sa propre limite {@code REGISTER_NEW_VISITORS_MAX_ATTEMPTS} (30 par défaut, relevée à
 * {@code REGISTER_MAX_ATTEMPTS} si elle est plus basse) : tant que le proxy n'envoie pas X-Forwarded-For, les vrais nouveaux visiteurs
 * partagent encore une limite pendant {@code VISITOR_COOKIE_MATURITY}, mais elle est plus large et séparée de celle
 * des scripts sans cookie ({@code |v|none}, limite ordinaire) ; un client qui jette ses cookies reste borné par elle.
 */
@Service
public class RegistrationRateLimiter {

    private final MongoTemplate mongo;
    private final Clock clock;
    private final int maxAttempts;
    private final int sharedMaxAttempts;
    private final int newVisitorsMaxAttempts;
    private final Duration window;

    public RegistrationRateLimiter(MongoTemplate mongo, Clock clock, int maxAttempts, Duration window) {
        this(mongo, clock, maxAttempts, window, maxAttempts);
    }

    /** Nouveaux visiteurs limités comme les autres navigateurs ({@code REGISTER_MAX_ATTEMPTS}). */
    public RegistrationRateLimiter(MongoTemplate mongo, Clock clock, int maxAttempts, Duration window,
                                   int sharedMaxAttempts) {
        this(mongo, clock, maxAttempts, window, sharedMaxAttempts, maxAttempts);
    }

    @Autowired
    public RegistrationRateLimiter(MongoTemplate mongo, Clock clock,
                                   @Value("${app.registration.max-attempts:10}") int maxAttempts,
                                   @Value("${app.registration.window:PT1H}") Duration window,
                                   @Value("${app.registration.shared-max-attempts:200}") int sharedMaxAttempts,
                                   @Value("${app.registration.new-visitors-max-attempts:30}") int newVisitorsMaxAttempts) {
        if (maxAttempts < 1 || sharedMaxAttempts < 1 || window.isNegative() || window.isZero()) {
            throw new IllegalStateException("REGISTER_MAX_ATTEMPTS, REGISTER_SHARED_MAX_ATTEMPTS and "
                    + "REGISTER_RATE_WINDOW must be positive.");
        }
        this.mongo = mongo;
        this.clock = clock;
        this.maxAttempts = maxAttempts;
        this.sharedMaxAttempts = sharedMaxAttempts;
        // Partagée par tous les nouveaux visiteurs : jamais plus basse que la limite d'un seul navigateur.
        this.newVisitorsMaxAttempts = Math.max(newVisitorsMaxAttempts, maxAttempts);
        this.window = window;
    }

    /** Limite effective du compteur commun des nouveaux visiteurs (au moins {@code REGISTER_MAX_ATTEMPTS}). */
    int newVisitorsMaxAttempts() {
        return newVisitorsMaxAttempts;
    }

    /** Compte une tentative pour cette adresse (non partagée). */
    public void acquire(String clientKey) {
        acquire(ClientAddress.of(clientKey));
    }

    /** Compte une tentative pour ce client ; lève {@link RegistrationRateLimitedException} au-delà de la limite. */
    public void acquire(ClientAddress client) {
        Instant now = Instant.now(clock);
        if (!client.shared()) {
            check(increment(client.ip(), now), maxAttempts, now);
            return;
        }
        check(increment("shared|" + client.addressKey(), now),
                client.newVisitor() ? newVisitorsMaxAttempts : maxAttempts, now);
        check(increment("shared|" + client.ip(), now), sharedMaxAttempts, now);
    }

    private static void check(RegistrationAttempt attempt, int limit, Instant now) {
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
