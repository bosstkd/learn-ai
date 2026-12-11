package com.learnai.flashcard;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.FindAndReplaceOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Component;

/**
 * Copies de secours des états de révision (story #100, collection {@value #COLLECTION}, même format et même
 * {@code _id} que {@code flashcard_review_states}). Déploiement progressif depuis une version ANTÉRIEURE à la
 * story #98 : une telle instance, à son redémarrage, supprime les cartes qu'elle ne connaît pas et TOUS les états
 * dont la carte lui est inconnue ({@code cardId $nin}). Elle ignore cette collection : les états supprimés y
 * restent et sont rétablis par {@link #reconcile} (appelé par {@link FlashcardSeeder#load}, au démarrage et par
 * {@link FlashcardSeeder#repair}).
 * <ul>
 *   <li>chaque écriture d'état par cette version est recopiée ({@link #save}, conditionnée par {@code reviews} :
 *   une copie plus récente n'est jamais remplacée par une plus ancienne) ;</li>
 *   <li>un état légitimement supprimé (carte renommée, carte retirée purgée) l'est aussi ici ;</li>
 *   <li>{@link #reconcile} : copie les états absents ou plus récents (écrits par une ancienne instance) puis
 *   rétablit les états absents dont la carte est connue.</li>
 * </ul>
 */
@Component
public class FlashcardStateBackups {

    public static final String COLLECTION = "flashcard_review_state_backups";

    private static final Logger log = LoggerFactory.getLogger(FlashcardStateBackups.class);

    private final MongoTemplate mongo;

    public FlashcardStateBackups(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    /** Recopie l'état {@code state} (sans effet si la copie est déjà aussi récente) ; jamais d'exception. */
    public void save(ReviewState state) {
        try {
            Query older = Query.query(Criteria.where("_id").is(state.id()).orOperator(
                    Criteria.where("reviews").lt(state.reviews()), Criteria.where("reviews").exists(false)));
            mongo.findAndReplace(older, state, FindAndReplaceOptions.options().upsert(), ReviewState.class,
                    COLLECTION);
        } catch (DuplicateKeyException e) {
            // copie au moins aussi récente déjà présente
        } catch (RuntimeException e) {
            log.warn("Review state {} not backed up: {}", state.id(), e.toString());
        }
    }

    /**
     * Story #48 : remplace la copie par {@code state} quel que soit son nombre de révisions (état remis en révision
     * sans nouvelle révision : {@link #save} ne le recopierait pas) ; jamais d'exception.
     */
    public void replace(ReviewState state) {
        try {
            mongo.findAndReplace(Query.query(Criteria.where("_id").is(state.id())), state,
                    FindAndReplaceOptions.options().upsert(), ReviewState.class, COLLECTION);
        } catch (RuntimeException e) {
            log.warn("Review state {} not backed up: {}", state.id(), e.toString());
        }
    }

    /** Supprime la copie de l'état {@code stateId}. */
    public void remove(String stateId) {
        mongo.remove(Query.query(Criteria.where("_id").is(stateId)), COLLECTION);
    }

    /** Supprime les copies des états de la carte {@code cardId}. */
    public void removeByCard(String cardId) {
        mongo.remove(Query.query(Criteria.where("cardId").is(cardId)), COLLECTION);
    }

    /**
     * Rapproche états et copies : copie les états sans copie à jour, puis rétablit les états supprimés dont la
     * carte est dans {@code knownCardIds} (insertion : un état réécrit entre-temps est gardé) ; supprime les copies
     * des cartes inconnues révisées pour la dernière fois avant {@code forgetBefore}. Lecture des seuls
     * {@code _id}/{@code cardId}/{@code reviews} des deux collections, puis des documents à écrire.
     */
    public Result reconcile(Set<String> knownCardIds, Instant forgetBefore) {
        Map<String, Integer> states = reviewsById(ReviewState.class, null);
        Map<String, Integer> backups = reviewsById(null, COLLECTION);
        List<String> toBackUp = new ArrayList<>();
        states.forEach((id, reviews) -> {
            Integer copy = backups.get(id);
            if (copy == null || copy < reviews) {
                toBackUp.add(id);
            }
        });
        for (ReviewState s : find(toBackUp, null)) {
            save(s);
        }
        List<String> missing = backups.keySet().stream().filter(id -> !states.containsKey(id)).toList();
        int restored = 0;
        int forgotten = 0;
        for (ReviewState s : find(missing, COLLECTION)) {
            if (knownCardIds.contains(s.cardId())) {
                try {
                    mongo.insert(s);
                    restored++;
                } catch (DuplicateKeyException e) {
                    // état réécrit entre-temps : il est gardé
                }
            } else if (s.lastReviewedAt() == null || s.lastReviewedAt().isBefore(forgetBefore)) {
                forgotten += (int) mongo.remove(Query.query(Criteria.where("_id").is(s.id())
                        .and("lastReviewedAt").is(s.lastReviewedAt())), COLLECTION).getDeletedCount();
            }
        }
        return new Result(toBackUp.size(), restored, forgotten);
    }

    private Map<String, Integer> reviewsById(Class<?> type, String collection) {
        Query all = new Query();
        all.fields().include("_id").include("reviews");
        List<Document> docs = type != null ? mongo.find(all, Document.class, mongo.getCollectionName(type))
                : mongo.find(all, Document.class, collection);
        Map<String, Integer> reviews = new HashMap<>();
        for (Document d : docs) {
            Object value = d.get("reviews");
            reviews.put(String.valueOf(d.get("_id")), value instanceof Number n ? n.intValue() : 0);
        }
        return reviews;
    }

    private List<ReviewState> find(Collection<String> ids, String collection) {
        if (ids.isEmpty()) {
            return List.of();
        }
        Query query = Query.query(Criteria.where("_id").in(ids));
        return collection == null ? mongo.find(query, ReviewState.class)
                : mongo.find(query, ReviewState.class, collection);
    }

    /** Copies écrites, états rétablis, copies oubliées (cartes inconnues depuis longtemps). */
    public record Result(int backedUp, int restored, int forgotten) {
    }
}
