package com.learnai.auth;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

/**
 * Volume GLOBAL récent d'inscriptions (preuves de travail acceptées), toutes IP et instances confondues : un
 * compteur par fenêtre fixe {@code REGISTER_POW_ADAPTIVE_WINDOW} (collection {@code registration_volume},
 * {@code $inc} atomique, TTL). {@link #recent()} = fenêtre courante + fenêtre précédente pondérée par la part non
 * écoulée de la fenêtre courante (fenêtre glissante approchée : pas de chute brutale au changement de fenêtre).
 * Sert à durcir la preuve de travail pendant une vague d'inscriptions ({@link RegistrationChallengeService}).
 */
@Component
public class RegistrationVolume {

    /** Aucun suivi (preuve de travail non adaptative). */
    public static final RegistrationVolume NONE = new RegistrationVolume(null, Clock.systemUTC(), Duration.ofHours(1));

    private final MongoTemplate mongo;
    private final Clock clock;
    private final Duration window;

    @Autowired
    public RegistrationVolume(MongoTemplate mongo, Clock clock,
                              @Value("${app.registration.pow-adaptive-window:PT1H}") Duration window) {
        if (window.isNegative() || window.isZero()) {
            throw new IllegalStateException("REGISTER_POW_ADAPTIVE_WINDOW must be positive.");
        }
        this.mongo = mongo;
        this.clock = clock;
        this.window = window;
    }

    /** Inscriptions récentes (fenêtre glissante approchée) ; 0 si non suivi. */
    public double recent() {
        if (mongo == null) {
            return 0;
        }
        Instant now = clock.instant();
        Instant start = windowStart(now);
        Instant previous = start.minus(window);
        List<Window> counters = mongo.find(Query.query(Criteria.where("_id").in(key(start), key(previous))),
                Window.class);
        long current = counters.stream().filter(w -> w.id().equals(key(start))).mapToLong(Window::count).sum();
        long before = counters.stream().filter(w -> w.id().equals(key(previous))).mapToLong(Window::count).sum();
        return weighted(current, before, Duration.between(start, now).toMillis() / (double) window.toMillis());
    }

    /** Compte une inscription (preuve acceptée). */
    public void record() {
        if (mongo == null) {
            return;
        }
        Instant start = windowStart(clock.instant());
        Query query = Query.query(Criteria.where("_id").is(key(start)));
        // Conservé deux fenêtres : il sert encore de « fenêtre précédente ».
        Update update = new Update().inc("count", 1).setOnInsert("expiresAt", start.plus(window.multipliedBy(2)));
        try {
            mongo.upsert(query, update, Window.class);
        } catch (DuplicateKeyException e) {
            mongo.upsert(query, update, Window.class); // création simultanée par une autre instance
        }
    }

    /** Fenêtre glissante approchée (pure) : courante + précédente × part non écoulée. */
    static double weighted(long current, long previous, double elapsedFraction) {
        double elapsed = Math.max(0, Math.min(1, elapsedFraction));
        return current + previous * (1 - elapsed);
    }

    Instant windowStart(Instant now) {
        long size = window.toMillis();
        return Instant.ofEpochMilli(Math.floorDiv(now.toEpochMilli(), size) * size);
    }

    private static String key(Instant start) {
        return String.valueOf(start.toEpochMilli());
    }

    /** Compteur d'une fenêtre (collection {@code registration_volume}). */
    @Document(collection = "registration_volume")
    record Window(@Id String id, long count,
                  @Indexed(name = "ttl_registration_volume", expireAfter = "0s") Instant expiresAt) {
    }
}
