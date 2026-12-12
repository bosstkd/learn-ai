package com.learnai.flashcard;

import com.learnai.activity.StudySource;
import com.learnai.activity.StudyTime;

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
    private StudyTime studyTime;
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
        ReviewSession session = mongo.insert(new ReviewSession(null, userId, start.roadmapId(), start.ratings(),
                start.measuredDurationMs(), (int) Math.min(verified, start.ratings()), start.startedAt(),
                start.lastRatingAt()));
        if (studyTime != null) { // story #63 : temps de la séance, plafonné par carte notée
            studyTime.credit(userId, StudySource.REVIEW, null, studyDuration(session));
        }
        return session;
    }

    /** Seuils du calibrage appliqués : revus en ligne (story #138) s'il y en a, sinon ceux de la configuration. */
    public ReviewTiming.Thresholds thresholds() {
        ReviewTimingThresholdsSetting online = onlineThresholds();
        return online == null ? thresholds : online.thresholds();
    }

    /** Seuils de la configuration (variables d'environnement), même si une révision en ligne les remplace. */
    public ReviewTiming.Thresholds configuredThresholds() {
        return thresholds;
    }

    private ReviewTimingThresholdsSetting onlineThresholds() {
        ReviewTimingThresholdsSetting online = mongo.findById(ReviewTimingThresholdsSetting.ID,
                ReviewTimingThresholdsSetting.class);
        if (online == null) {
            return null;
        }
        try {
            online.thresholds();
            return online;
        } catch (IllegalArgumentException e) {
            return null; // valeurs invalides (écriture directe en base) => configuration
        }
    }

    /**
     * Calibrage actuel (mis en cache {@code REVIEW_TIMING_CACHE_TTL} ; une révision faite sur une autre instance
     * s'applique au plus tard à l'expiration du cache).
     */
    public ReviewTiming.Calibration calibration() {
        Instant now = clock.instant();
        ReviewTiming.Calibration current = cached;
        if (current != null && cachedAt != null && now.isBefore(cachedAt.plus(cacheTtl))) {
            return current;
        }
        ReviewTimingThresholdsSetting online = onlineThresholds();
        current = measure(now, online == null ? thresholds : online.thresholds())
                .withReview(thresholds, online == null ? null : online.review());
        cached = current;
        cachedAt = now;
        return current;
    }

    private ReviewTiming.Calibration measure(Instant now, ReviewTiming.Thresholds applied) {
        Instant since = now.minus(window);
        List<ReviewSession> sessions = mongo.find(Query.query(Criteria.where("endedAt").gte(since))
                .with(Sort.by(Sort.Direction.DESC, "endedAt")).limit(MAX_SESSIONS_READ), ReviewSession.class);
        return ReviewTiming.of(sessions, since, applied);
    }

    /**
     * Story #138 : un administrateur ({@code reviewedBy}) confronte les seuils aux mesures et les fixe : enregistrés
     * avec ce que les mesures montraient au moment de la révision (calculées avec les NOUVEAUX seuils), appliqués
     * tout de suite sur cette instance. Renvoie le nouveau calibrage.
     */
    public ReviewTiming.Calibration reviewThresholds(ReviewTiming.Thresholds revised, String reviewedBy) {
        Instant now = clock.instant();
        ReviewTiming.Calibration measured = measure(now, revised);
        mongo.save(new ReviewTimingThresholdsSetting(ReviewTimingThresholdsSetting.ID, revised.minSessions(),
                revised.minLearners(), revised.maxSecondsPerCard(), reviewedBy, now, measured.sessions(),
                measured.learners(), measured.suggestedMaxSecondsPerCard()));
        clearCache();
        return calibration();
    }

    /** Story #138 : révision en ligne retirée => seuils de la configuration. */
    public ReviewTiming.Calibration resetThresholds() {
        mongo.remove(Query.query(Criteria.where("_id").is(ReviewTimingThresholdsSetting.ID)),
                ReviewTimingThresholdsSetting.class);
        clearCache();
        return calibration();
    }

    /** Oublie le calibrage en mémoire (tests). */
    public void clearCache() {
        cached = null;
        cachedAt = null;
    }

    /** Story #63 : temps d'apprentissage (facultatif : absent dans les tests unitaires). */
    @Autowired(required = false)
    public void setStudyTime(StudyTime studyTime) {
        this.studyTime = studyTime;
    }

    /**
     * Temps crédité d'une séance (pur) : durée mesurée par le serveur, au plus
     * {@link ReviewTiming#MAX_SECONDS_PER_CARD} secondes par note.
     */
    public static Duration studyDuration(ReviewSession session) {
        if (session == null || session.durationMs() <= 0 || session.reviewedCards() <= 0) {
            return Duration.ZERO;
        }
        long capMs = (long) session.reviewedCards() * ReviewTiming.MAX_SECONDS_PER_CARD * 1000L;
        return Duration.ofMillis(Math.min(session.durationMs(), capMs));
    }
}
