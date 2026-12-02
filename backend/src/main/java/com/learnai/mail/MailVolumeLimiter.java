package com.learnai.mail;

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
import org.springframework.stereotype.Component;

/**
 * Plafond GLOBAL d'emails mis en file (toutes adresses IP et toutes instances confondues) : au plus
 * {@code MAIL_VOLUME_MAX} emails par fenêtre fixe {@code MAIL_VOLUME_WINDOW} (0 = sans plafond). Complète la limite
 * par IP et la preuve de travail de l'inscription : une attaque répartie sur de nombreuses adresses ne peut pas
 * faire envoyer plus que ce volume. Compteur partagé : collection {@code email_volume} (1 document par fenêtre,
 * {@code $inc} atomique, purgé par TTL). Base indisponible => envoi refusé (la mise en file échouerait aussi).
 */
@Component
public class MailVolumeLimiter {

    /** Sans plafond. */
    public static final MailVolumeLimiter UNLIMITED = new MailVolumeLimiter(null, Clock.systemUTC(), 0, Duration.ofHours(1));

    private final MongoTemplate mongo;
    private final Clock clock;
    private final long max;
    private final Duration window;

    @Autowired
    public MailVolumeLimiter(MongoTemplate mongo, Clock clock,
                             @Value("${app.mail.volume.max-per-window:500}") long max,
                             @Value("${app.mail.volume.window:PT1H}") Duration window) {
        if (max < 0 || window.isNegative() || window.isZero()) {
            throw new IllegalStateException("MAIL_VOLUME_MAX must be >= 0 and MAIL_VOLUME_WINDOW > 0.");
        }
        this.mongo = mongo;
        this.clock = clock;
        this.max = max;
        this.window = window;
    }

    public boolean enabled() {
        return max > 0;
    }

    public long max() {
        return max;
    }

    public Duration window() {
        return window;
    }

    /** Compte un email ; @return {@code false} si le plafond de la fenêtre courante est atteint (email refusé) */
    public boolean tryAcquire() {
        if (!enabled()) {
            return true;
        }
        Instant start = windowStart(clock.instant());
        try {
            return increment(start) <= max;
        } catch (DuplicateKeyException e) {
            return increment(start) <= max; // création simultanée du compteur par une autre instance
        }
    }

    private long increment(Instant start) {
        MailVolumeWindow counter = mongo.findAndModify(
                Query.query(Criteria.where("_id").is(String.valueOf(start.toEpochMilli()))),
                new Update().inc("count", 1).setOnInsert("expiresAt", start.plus(window)),
                FindAndModifyOptions.options().upsert(true).returnNew(true), MailVolumeWindow.class);
        return counter == null ? Long.MAX_VALUE : counter.getCount();
    }

    /** Début de la fenêtre fixe contenant {@code now} (fonction pure). */
    Instant windowStart(Instant now) {
        long size = window.toMillis();
        return Instant.ofEpochMilli(Math.floorDiv(now.toEpochMilli(), size) * size);
    }
}
