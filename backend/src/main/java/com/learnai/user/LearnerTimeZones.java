package com.learnai.user;

import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

/**
 * Fuseau horaire de chaque apprenant (story #94) : il définit son « jour » (échéances des flashcards à minuit,
 * répétitions du jour, plafond de nouvelles cartes par jour). Le navigateur envoie son fuseau IANA dans l'en-tête
 * {@link #HEADER} ; il est retenu dans {@code users.timeZone} à chaque révision ({@link #remember}) pour le
 * tableau de bord. Sans fuseau connu : {@code app.flashcards.day-zone} ({@code FLASHCARDS_DAY_ZONE}, UTC).
 */
@Component
public class LearnerTimeZones {

    /** En-tête HTTP portant le fuseau IANA du navigateur (ex. {@code Europe/Paris}). */
    public static final String HEADER = "X-Time-Zone";

    private static final String FIELD = "timeZone";

    private final MongoTemplate mongo;
    private final ZoneId defaultZone;

    public LearnerTimeZones(MongoTemplate mongo, @Value("${app.flashcards.day-zone:UTC}") String defaultZone) {
        this.mongo = mongo;
        this.defaultZone = ZoneId.of(defaultZone);
    }

    public ZoneId defaultZone() {
        return defaultZone;
    }

    /**
     * Fuseau IANA d'un en-tête ; vide si absent ou blanc.
     *
     * @throws InvalidTimeZoneException identifiant inconnu ou décalage fixe (seules les régions IANA sont admises)
     */
    public static Optional<ZoneId> parse(String value) {
        if (value == null || value.isBlank()) {
            return Optional.empty();
        }
        String id = value.trim();
        if (id.length() > 64 || !ZoneId.getAvailableZoneIds().contains(id)) {
            throw new InvalidTimeZoneException();
        }
        try {
            return Optional.of(ZoneId.of(id));
        } catch (DateTimeException e) {
            throw new InvalidTimeZoneException();
        }
    }

    /** Fuseau retenu pour l'apprenant, sinon le fuseau par défaut (1 lecture par projection). */
    public ZoneId zoneOf(String userId) {
        Query query = Query.query(Criteria.where("_id").is(userId));
        query.fields().include(FIELD);
        User user = mongo.findOne(query, User.class);
        String stored = user == null ? null : user.getTimeZone();
        if (stored != null && ZoneId.getAvailableZoneIds().contains(stored)) {
            return ZoneId.of(stored);
        }
        return defaultZone;
    }

    /** Fuseau de la requête s'il est fourni, sinon celui retenu pour l'apprenant (aucune écriture). */
    public ZoneId resolve(String userId, String header) {
        return parse(header).orElseGet(() -> zoneOf(userId));
    }

    /**
     * Comme {@link #resolve}, et retient le fuseau de la requête pour l'apprenant (écriture conditionnelle : rien
     * n'est modifié s'il est inchangé).
     */
    public ZoneId remember(String userId, String header) {
        Optional<ZoneId> requested = parse(header);
        if (requested.isEmpty()) {
            return zoneOf(userId);
        }
        String id = requested.get().getId();
        mongo.updateFirst(Query.query(Criteria.where("_id").is(userId).and(FIELD).ne(id)),
                new Update().set(FIELD, id), User.class);
        return requested.get();
    }
}
