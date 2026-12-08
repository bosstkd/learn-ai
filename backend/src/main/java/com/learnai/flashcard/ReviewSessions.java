package com.learnai.flashcard;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

/**
 * Story #125 : séances de révision enregistrées côté serveur (collection {@code flashcard_review_sessions}) et
 * calibrage du budget par carte ({@link ReviewTiming}) sur la fenêtre {@code REVIEW_TIMING_WINDOW}. Le calibrage est
 * gardé en mémoire {@code REVIEW_TIMING_CACHE_TTL} (PT0S = recalculé à chaque appel) : au plus
 * {@link #MAX_SESSIONS_READ} séances lues (les plus récentes).
 *
 * <p>Story #126 : la durée n'est plus déclarée par le navigateur. {@link #start} ouvre la séance (heure serveur),
 * chaque révision enregistrée l'incrémente ({@link #countRating}), {@link #record} la consomme : durée = du
 * démarrage à la dernière note ENREGISTRÉE, nombre de notes = celles vues par le serveur. Seuils du calibrage
 * configurables ({@link ReviewTiming.Thresholds}).
 */
@Service
public class ReviewSessions {

    static final int MAX_SESSIONS_READ = 5000;

    private final MongoTemplate mongo;
    private final Clock clock;
    private final Duration window;
    private final Duration cacheTtl;
    private final Duration maxDuration;
    private final ReviewTiming.Thresholds thresholds;
    private volatile ReviewTiming.Calibration cached;
    private volatile Instant cachedAt;

    @Autowired
    public ReviewSessions(MongoTemplate mongo, Clock clock,
                          @Value("${app.flashcards.timing-window:P30D}") Duration window,
                          @Value("${app.flashcards.timing-cache-ttl:PT10M}") Duration cacheTtl,
                          @Value("${app.flashcards.session-max-duration:PT4H}") Duration maxDuration,
                          @Value("${app.flashcards.timing-min-sessions:" + ReviewTiming.MIN_SESSIONS + "}") int minSessions,
                          @Value("${app.flashcards.timing-min-learners:" + ReviewTiming.MIN_LEARNERS + "}") int minLearners,
                          @Value("${app.flashcards.timing-max-seconds-per-card:" + ReviewTiming.MAX_SECONDS_PER_CARD + "}")
                          int maxSecondsPerCard) {
        this(mongo, clock, window, cacheTtl, maxDuration,
                new ReviewTiming.Thresholds(minSessions, minLearners, maxSecondsPerCard));
    }

    ReviewSessions(MongoTemplate mongo, Clock clock, Duration window, Duration cacheTtl, Duration maxDuration,
                   ReviewTiming.Thresholds thresholds) {
        if (maxDuration.isNegative() || maxDuration.isZero()) {
            throw new IllegalArgumentException("app.flashcards.session-max-duration must be positive");
        }
        this.mongo = mongo;
        this.clock = clock;
        this.window = window;
        this.cacheTtl = cacheTtl;
        this.maxDuration = maxDuration;
        this.thresholds = thresholds;
    }

    /** Ouvre une séance (heure serveur) ; oubliée après {@code REVIEW_SESSION_MAX_DURATION}. */
    public ReviewSessionStart start(String userId, String roadmapId) {
        Instant now = clock.instant();
        return mongo.insert(new ReviewSessionStart(UUID.randomUUID().toString(), userId, roadmapId, now, 0, null,
                now.plus(maxDuration)));
    }

    /** Une note vient d'être enregistrée pour l'apprenant : comptée dans ses séances ouvertes (1 écriture). */
    public void countRating(String userId, Instant at) {
        mongo.updateMulti(Query.query(Criteria.where("userId").is(userId).and("startedAt").lte(at)
                        .and("expiresAt").gt(at)),
                new Update().inc("ratings", 1).set("lastRatingAt", at), ReviewSessionStart.class);
    }

    /**
     * Enregistre la séance {@code sessionId} terminée (consommée atomiquement : une seule fois) avec la durée et
     * le nombre de notes MESURÉS PAR LE SERVEUR ; {@code verifiedCards} = cartes distinctes de l'apprenant dont la
     * dernière révision tombe dans la séance. Séance sans note : rien d'enregistré (null).
     *
     * @throws ReviewSessionNotFoundException séance inconnue, d'un autre apprenant, déjà enregistrée ou expirée
     */
    public ReviewSession record(String userId, String sessionId) {
        Instant now = clock.instant();
        ReviewSessionStart start = mongo.findAndRemove(Query.query(Criteria.where("_id").is(sessionId)
                .and("userId").is(userId).and("expiresAt").gt(now)), ReviewSessionStart.class);
        if (start == null) {
            throw new ReviewSessionNotFoundException();
        }
        if (start.ratings() <= 0) {
            return null;
        }
        long verified = mongo.count(Query.query(Criteria.where("userId").is(userId)
                .and("lastReviewedAt").gte(start.startedAt())), ReviewState.class);
        return mongo.insert(new ReviewSession(null, userId, start.roadmapId(), start.ratings(),
                start.measuredDurationMs(), (int) Math.min(verified, start.ratings()), start.startedAt(),
                start.lastRatingAt()));
    }

    /** Seuils du calibrage appliqués. */
    public ReviewTiming.Thresholds thresholds() {
        return thresholds;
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
        current = ReviewTiming.of(sessions, since, thresholds);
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
