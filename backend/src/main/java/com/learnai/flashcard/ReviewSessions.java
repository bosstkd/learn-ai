package com.learnai.flashcard;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;

/**
 * Story #125 : séances de révision enregistrées côté serveur (collection {@code flashcard_review_sessions}) et
 * calibrage du budget par carte ({@link ReviewTiming}) sur la fenêtre {@code REVIEW_TIMING_WINDOW}. Le calibrage est
 * gardé en mémoire {@code REVIEW_TIMING_CACHE_TTL} (PT0S = recalculé à chaque appel) : au plus
 * {@link #MAX_SESSIONS_READ} séances lues (les plus récentes).
 */
@Service
public class ReviewSessions {

    /** Marge ajoutée au début de séance déclaré pour retrouver les révisions enregistrées (horloges, réseau). */
    static final Duration CLOCK_MARGIN = Duration.ofSeconds(30);
    static final int MAX_SESSIONS_READ = 5000;

    private final MongoTemplate mongo;
    private final Clock clock;
    private final Duration window;
    private final Duration cacheTtl;
    private volatile ReviewTiming.Calibration cached;
    private volatile Instant cachedAt;

    public ReviewSessions(MongoTemplate mongo, Clock clock,
                          @Value("${app.flashcards.timing-window:P30D}") Duration window,
                          @Value("${app.flashcards.timing-cache-ttl:PT10M}") Duration cacheTtl) {
        this.mongo = mongo;
        this.clock = clock;
        this.window = window;
        this.cacheTtl = cacheTtl;
    }

    /**
     * Enregistre une séance terminée ; {@code verifiedCards} = cartes de l'apprenant dont la dernière révision
     * enregistrée tombe dans la séance (une carte revue plusieurs fois le même jour compte une fois).
     */
    public ReviewSession record(String userId, String roadmapId, int reviewedCards, long durationMs) {
        Instant now = clock.instant();
        Instant startedAt = now.minusMillis(durationMs);
        long verified = mongo.count(Query.query(Criteria.where("userId").is(userId)
                .and("lastReviewedAt").gte(startedAt.minus(CLOCK_MARGIN))), ReviewState.class);
        ReviewSession session = new ReviewSession(null, userId, roadmapId, reviewedCards, durationMs,
                (int) Math.min(verified, reviewedCards), startedAt, now);
        return mongo.insert(session);
    }

    /** Calibrage actuel (mis en cache). */
    public ReviewTiming.Calibration calibration() {
        Instant now = clock.instant();
        ReviewTiming.Calibration current = cached;
        if (current != null && cachedAt != null && now.isBefore(cachedAt.plus(cacheTtl))) {
            return current;
        }
        Instant since = now.minus(window);
        List<ReviewSession> sessions = mongo.find(Query.query(Criteria.where("endedAt").gte(since))
                .with(Sort.by(Sort.Direction.DESC, "endedAt")).limit(MAX_SESSIONS_READ), ReviewSession.class);
        current = ReviewTiming.of(sessions, since);
        cached = current;
        cachedAt = now;
        return current;
    }

    /** Oublie le calibrage en mémoire (tests). */
    public void clearCache() {
        cached = null;
        cachedAt = null;
    }
}
