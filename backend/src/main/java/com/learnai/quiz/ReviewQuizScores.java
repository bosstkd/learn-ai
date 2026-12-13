package com.learnai.quiz;

import java.time.Clock;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

/**
 * Story #163 : résultats du quiz de révision mixte retenus pour la pondération. {@link #record} = 1 upsert
 * ({@code $push} borné aux {@link #RECENT_ANSWERS} dernières réponses) ; jamais d'exception (une écriture en échec ne
 * doit pas empêcher la correction) ; {@link #of} = 1 lecture par identifiants.
 */
@Component
public class ReviewQuizScores {

    public static final String COLLECTION = "review_quiz_scores";
    /** Nombre de réponses récentes retenues par cours (fenêtre glissante : les anciennes réponses sortent). */
    public static final int RECENT_ANSWERS = 10;

    private static final Logger LOG = LoggerFactory.getLogger(ReviewQuizScores.class);

    private final MongoTemplate mongo;
    private final Clock clock;

    public ReviewQuizScores(MongoTemplate mongo, Clock clock) {
        this.mongo = mongo;
        this.clock = clock;
    }

    /** Note une réponse (juste ou fausse) au quiz mixte pour le cours {@code courseId}. */
    public void record(String userId, String courseId, boolean correct) {
        try {
            Update update = new Update()
                    .setOnInsert("userId", userId)
                    .setOnInsert("courseId", courseId)
                    .set("updatedAt", clock.instant());
            update.push("recent").slice(-RECENT_ANSWERS).each(correct);
            mongo.upsert(Query.query(Criteria.where("_id").is(ReviewQuizScore.key(userId, courseId))), update,
                    ReviewQuizScore.class);
        } catch (RuntimeException e) {
            LOG.warn("Review quiz answer of {} for {} not recorded: {}", userId, courseId, e.toString());
        }
    }

    /** Résultats récents de l'apprenant pour les cours {@code courseIds} (cours sans réponse absents). */
    public Map<String, ReviewQuizScore> of(String userId, Collection<String> courseIds) {
        List<String> ids = courseIds.stream().map(c -> ReviewQuizScore.key(userId, c)).toList();
        Map<String, ReviewQuizScore> out = new HashMap<>();
        if (ids.isEmpty()) {
            return out;
        }
        mongo.find(Query.query(Criteria.where("_id").in(ids)), ReviewQuizScore.class)
                .forEach(s -> out.put(s.courseId(), s));
        return out;
    }
}
