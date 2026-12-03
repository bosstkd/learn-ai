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
 * Compte aussi, par adresse cliente ({@link ClientAddress#addressKey()}), les inscriptions récentes de cette adresse
 * (documents {@code a|<adresse>|<fenêtre>}) : la hausse la plus forte vise l'adresse qui inscrit en série.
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

    /** Inscriptions récentes, toutes adresses confondues (fenêtre glissante approchée) ; 0 si non suivi. */
    public double recent() {
        return recent(null).global();
    }

    /**
     * Inscriptions récentes toutes adresses confondues ET depuis cette adresse ({@code address} = clé de
     * {@link ClientAddress#addressKey()}, null = sans objet => 0) : une seule lecture.
     */
    public Recent recent(String address) {
        if (mongo == null) {
            return new Recent(0, 0);
        }
        Instant now = clock.instant();
        Instant start = windowStart(now);
        Instant previous = start.minus(window);
        List<String> ids = address == null
                ? List.of(key(null, start), key(null, previous))
                : List.of(key(null, start), key(null, previous), key(address, start), key(address, previous));
        List<Window> counters = mongo.find(Query.query(Criteria.where("_id").in(ids)), Window.class);
        double elapsed = Duration.between(start, now).toMillis() / (double) window.toMillis();
        double global = weighted(count(counters, key(null, start)), count(counters, key(null, previous)), elapsed);
        double fromAddress = address == null ? 0
                : weighted(count(counters, key(address, start)), count(counters, key(address, previous)), elapsed);
        return new Recent(global, fromAddress);
    }

    /** Compte une inscription (preuve acceptée), toutes adresses confondues. */
    public void record() {
        record(null);
    }

    /** Compte une inscription (preuve acceptée) au total et, si {@code address} n'est pas null, pour cette adresse. */
    public void record(String address) {
        if (mongo == null) {
            return;
        }
        Instant start = windowStart(clock.instant());
        increment(key(null, start), start);
        if (address != null) {
            increment(key(address, start), start);
        }
    }

    private void increment(String id, Instant start) {
        Query query = Query.query(Criteria.where("_id").is(id));
        // Conservé deux fenêtres : il sert encore de « fenêtre précédente ».
        Update update = new Update().inc("count", 1).setOnInsert("expiresAt", start.plus(window.multipliedBy(2)));
        try {
            mongo.upsert(query, update, Window.class);
        } catch (DuplicateKeyException e) {
            mongo.upsert(query, update, Window.class); // création simultanée par une autre instance
        }
    }

    private static long count(List<Window> counters, String id) {
        return counters.stream().filter(w -> w.id().equals(id)).mapToLong(Window::count).sum();
    }

    /** Volume récent : total (toutes adresses) et depuis l'adresse demandée. */
    public record Recent(double global, double address) {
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

    /** Total : {@code <epoch ms>} (format historique) ; par adresse : {@code a|<adresse>|<epoch ms>}. */
    private static String key(String address, Instant start) {
        return address == null ? String.valueOf(start.toEpochMilli()) : "a|" + address + "|" + start.toEpochMilli();
    }

    /** Compteur d'une fenêtre (collection {@code registration_volume}). */
    @Document(collection = "registration_volume")
    record Window(@Id String id, long count,
                  @Indexed(name = "ttl_registration_volume", expireAfter = "0s") Instant expiresAt) {
    }
}
