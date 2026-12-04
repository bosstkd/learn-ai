package com.learnai.flashcard;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

/**
 * Plafond ATOMIQUE de nouvelles cartes par jour (story #98) : compteur par apprenant et par jour de son fuseau
 * (collection {@code flashcard_new_card_quotas}, {@code _id} = {@code userId|AAAA-MM-JJ}), incrémenté par un
 * {@code findAndModify} CONDITIONNEL ({@code count < plafond} et carte pas encore comptée) : deux révisions
 * simultanées de cartes nouvelles ne peuvent plus dépasser le plafond, même sur plusieurs instances.
 * <ul>
 *   <li>La réservation est liée à la carte ({@code cardIds}) : deux révisions simultanées de la MÊME carte n'en
 *   consomment qu'une (l'insertion de l'état départage ensuite les deux requêtes).</li>
 *   <li>Le compteur du jour est créé avec le nombre d'états déjà introduits ce jour-là
 *   ({@code ReviewState.introducedAt}) : un déploiement en cours de journée ne double pas le plafond.</li>
 *   <li>Documents expirés par TTL ({@code expiresAt}, lendemain du jour + 1 jour).</li>
 * </ul>
 */
@Component
public class NewCardQuota {

    /** Compteur d'un apprenant pour un jour. */
    @Document(collection = "flashcard_new_card_quotas")
    public record Counter(@Id String id, String userId, String day, int count, List<String> cardIds,
                          @Indexed(name = "ttl_flashcard_new_card_quotas", expireAfterSeconds = 0) Instant expiresAt) {
    }

    private final MongoTemplate mongo;
    private final Clock clock;

    public NewCardQuota(MongoTemplate mongo, Clock clock) {
        this.mongo = mongo;
        this.clock = clock;
    }

    static String key(String userId, LocalDate day) {
        return userId + "|" + day;
    }

    /**
     * Réserve une place du jour (fuseau {@code zone}) pour la nouvelle carte {@code cardId} ; faux si le plafond
     * {@code limit} est atteint. Réserver deux fois la même carte ne consomme qu'une place.
     */
    public boolean reserve(String userId, String cardId, ZoneId zone, int limit) {
        Instant now = clock.instant();
        LocalDate day = LocalDate.ofInstant(now, zone);
        String key = key(userId, day);
        if (increment(key, cardId, limit) || alreadyReserved(key, cardId)) {
            return true;
        }
        if (mongo.findById(key, Counter.class) == null) {
            Instant startOfDay = day.atStartOfDay(zone).toInstant();
            int introduced = (int) mongo.count(Query.query(Criteria.where("userId").is(userId)
                    .and("introducedAt").gte(startOfDay)), ReviewState.class);
            try {
                mongo.insert(new Counter(key, userId, day.toString(), introduced, List.of(),
                        day.plusDays(2).atStartOfDay(zone).toInstant()));
            } catch (DuplicateKeyException e) {
                // créé au même moment par une autre requête
            }
            return increment(key, cardId, limit) || alreadyReserved(key, cardId);
        }
        return false;
    }

    /** Rend la place réservée pour {@code cardId} (révision finalement non enregistrée). */
    public void release(String userId, String cardId, ZoneId zone) {
        String key = key(userId, LocalDate.ofInstant(clock.instant(), zone));
        mongo.updateFirst(Query.query(Criteria.where("_id").is(key).and("cardIds").is(cardId)),
                new Update().inc("count", -1).pull("cardIds", cardId), Counter.class);
    }

    /** Places consommées aujourd'hui (fuseau {@code zone}) ; 0 sans compteur (tests, tableau de bord). */
    public int used(String userId, ZoneId zone) {
        Counter counter = mongo.findById(key(userId, LocalDate.ofInstant(clock.instant(), zone)), Counter.class);
        return counter == null ? 0 : counter.count();
    }

    private boolean increment(String key, String cardId, int limit) {
        Query free = Query.query(Criteria.where("_id").is(key).and("count").lt(limit).and("cardIds").ne(cardId));
        return mongo.findAndModify(free, new Update().inc("count", 1).push("cardIds", cardId),
                FindAndModifyOptions.options().returnNew(true), Counter.class) != null;
    }

    private boolean alreadyReserved(String key, String cardId) {
        return mongo.exists(Query.query(Criteria.where("_id").is(key).and("cardIds").is(cardId)), Counter.class);
    }
}
