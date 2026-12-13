package com.learnai.flashcard;

import com.learnai.user.LearnerZone;
import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import org.springframework.data.mongodb.core.FindAndReplaceOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Component;

/**
 * Story #48 : REMISE EN RÉVISION des flashcards de cours (module raté au quiz hebdomadaire). Chaque état SM-2 de
 * l'apprenant pour ces cours qui n'est pas déjà dû ({@code dueAt} futur) redevient dû AUJOURD'HUI et repart en
 * réapprentissage ({@link #requeued} : répétitions et intervalle à 0, facteur de facilité, historique et
 * {@code introducedAt} gardés => ni nouvelle carte, ni place du plafond de nouvelles cartes). Écriture conditionnée
 * par l'état lu ({@code reviews} et {@code dueAt}) : une révision simultanée l'emporte. Copie de secours remplacée.
 * Les cartes jamais révisées (sans état) sont déjà dues : rien à faire.
 */
@Component
public class FlashcardRequeue {

    private final MongoTemplate mongo;
    private final FlashcardStateBackups backups;
    private final Clock clock;

    public FlashcardRequeue(MongoTemplate mongo, FlashcardStateBackups backups, Clock clock) {
        this.mongo = mongo;
        this.backups = backups;
        this.clock = clock;
    }

    /** @return nombre d'états remis en révision */
    public int requeue(String userId, Collection<String> courseIds, LearnerZone zone) {
        if (courseIds == null || courseIds.isEmpty()) {
            return 0;
        }
        Instant now = clock.instant();
        Instant today = zone.dayStart(now);
        List<ReviewState> states = mongo.find(Query.query(Criteria.where("userId").is(userId)
                .and("courseId").in(courseIds).and("dueAt").gt(now)), ReviewState.class);
        int count = 0;
        for (ReviewState s : states) {
            ReviewState next = requeued(s, today);
            Query unchanged = Query.query(Criteria.where("_id").is(s.id()).and("reviews").is(s.reviews())
                    .and("dueAt").is(s.dueAt()));
            if (mongo.findAndReplace(unchanged, next, FindAndReplaceOptions.none(), ReviewState.class,
                    mongo.getCollectionName(ReviewState.class)) != null) {
                backups.replace(next);
                count++;
            }
        }
        return count;
    }

    /** État remis en révision (pur) : dû à {@code dueAt}, répétitions/intervalle à 0, pas de répétition du jour. */
    static ReviewState requeued(ReviewState s, Instant dueAt) {
        return new ReviewState(s.id(), s.userId(), s.cardId(), s.courseId(), 0, 0, s.easeFactor(), dueAt,
                s.lastReviewedAt(), s.lastRating(), s.reviews(), s.introducedAt(), null);
    }
}
