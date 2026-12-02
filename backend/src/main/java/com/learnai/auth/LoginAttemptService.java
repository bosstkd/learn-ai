package com.learnai.auth;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

/**
 * Compteur d'échecs de connexion : après {@code maxAttempts} échecs consécutifs (5 par défaut),
 * l'email est bloqué pendant {@code lockDuration} (15 minutes par défaut), même avec le bon mot
 * de passe. Le compteur repart de zéro après une réussite ou au début d'un blocage.
 */
@Service
public class LoginAttemptService {

    /** Durée de conservation d'un compteur sans nouvel échec. */
    static final Duration RETENTION = Duration.ofDays(1);

    private final MongoTemplate mongo;
    private final LoginAttemptRepository repository;
    private final Clock clock;
    private final int maxAttempts;
    private final Duration lockDuration;

    public LoginAttemptService(MongoTemplate mongo, LoginAttemptRepository repository, Clock clock,
                               @Value("${app.login.max-attempts:5}") int maxAttempts,
                               @Value("${app.login.lock-duration:PT15M}") Duration lockDuration) {
        if (maxAttempts < 1 || lockDuration.isNegative() || lockDuration.isZero()) {
            throw new IllegalStateException("LOGIN_MAX_ATTEMPTS and LOGIN_LOCK_DURATION must be positive.");
        }
        this.mongo = mongo;
        this.repository = repository;
        this.clock = clock;
        this.maxAttempts = maxAttempts;
        this.lockDuration = lockDuration;
    }

    public Duration lockDuration() {
        return lockDuration;
    }

    /** Temps de blocage restant pour cet email, vide s'il n'est pas bloqué. */
    public Optional<Duration> lockRemaining(String email) {
        Instant now = Instant.now(clock);
        return repository.findById(email)
                .map(LoginAttempt::getLockedUntil)
                .filter(until -> until.isAfter(now))
                .map(until -> Duration.between(now, until));
    }

    /** Enregistre un échec ; renvoie {@code true} s'il déclenche le blocage. Incrément atomique. */
    public boolean recordFailure(String email) {
        Instant now = Instant.now(clock);
        LoginAttempt attempt = mongo.findAndModify(
                Query.query(Criteria.where("_id").is(email)),
                new Update().inc("failures", 1).set("expiresAt", now.plus(RETENTION)),
                FindAndModifyOptions.options().upsert(true).returnNew(true),
                LoginAttempt.class);
        if (attempt == null || attempt.getFailures() < maxAttempts) {
            return false;
        }
        Instant until = now.plus(lockDuration);
        mongo.updateFirst(Query.query(Criteria.where("_id").is(email)),
                new Update().set("failures", 0).set("lockedUntil", until)
                        .set("expiresAt", until.plus(RETENTION)),
                LoginAttempt.class);
        return true;
    }

    /** Connexion réussie : les échecs précédents ne comptent plus. */
    public void recordSuccess(String email) {
        repository.deleteById(email);
    }
}
