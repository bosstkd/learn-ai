package com.learnai.exercise;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

/**
 * Story #250 : limite d'exécutions par apprenant, sur le modèle des fenêtres fixes de
 * {@link com.learnai.auth.LoginAttemptService} (compteur Mongo partagé par tous les backends, upsert atomique
 * {@code $inc}, fenêtre écoulée supprimée avant de compter, DuplicateKey = un second essai) : au plus
 * {@code app.code-run.max-per-window} (env {@code CODE_RUN_MAX_PER_WINDOW}, 10) exécutions par fenêtre
 * {@code app.code-run.window} (env {@code CODE_RUN_WINDOW}, PT1M) ; au-delà 429 {@code CODE_RUN_RATE_LIMITED}
 * {seconds} + Retry-After jusqu'à la fin de la fenêtre.
 */
@Service
public class CodeRunRateLimiter {

    private final MongoTemplate mongo;
    private final Clock clock;
    private final int maxPerWindow;
    private final Duration window;

    public CodeRunRateLimiter(MongoTemplate mongo, Clock clock,
                              @Value("${app.code-run.max-per-window:10}") int maxPerWindow,
                              @Value("${app.code-run.window:PT1M}") Duration window) {
        if (maxPerWindow < 1 || window == null || window.isNegative() || window.isZero()) {
            throw new IllegalStateException("CODE_RUN_MAX_PER_WINDOW and CODE_RUN_WINDOW must be positive.");
        }
        this.mongo = mongo;
        this.clock = clock;
        this.maxPerWindow = maxPerWindow;
        this.window = window;
    }

    public int maxPerWindow() {
        return maxPerWindow;
    }

    /** Compte une exécution de cet apprenant ; 429 ({@link CodeRunRateLimitedException}) au-delà de la limite. */
    public void acquire(String userId) {
        Instant now = clock.instant();
        Query mine = Query.query(Criteria.where("_id").is(userId));
        // Fenêtre écoulée : l'index TTL ne passe qu'environ toutes les minutes, on repart de zéro.
        mongo.remove(Query.query(Criteria.where("_id").is(userId).and("expiresAt").lte(now)), CodeRunAttempt.class);
        Update update = new Update().inc("count", 1).setOnInsert("expiresAt", now.plus(window));
        CodeRunAttempt attempt = upsert(mine, update);
        if (attempt != null && attempt.getCount() > maxPerWindow) {
            throw new CodeRunRateLimitedException(Duration.between(now, attempt.getExpiresAt()));
        }
    }

    private CodeRunAttempt upsert(Query query, Update update) {
        FindAndModifyOptions options = FindAndModifyOptions.options().upsert(true).returnNew(true);
        try {
            return mongo.findAndModify(query, update, options, CodeRunAttempt.class);
        } catch (DuplicateKeyException e) {
            // Deux premières exécutions simultanées : l'une a créé le document, l'autre l'incrémente.
            return mongo.findAndModify(query, update, options, CodeRunAttempt.class);
        }
    }
}
