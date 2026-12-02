package com.learnai.auth;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

/**
 * Protection de la connexion contre la force brute, sans permettre de bloquer le compte d'autrui :
 * <ul>
 *   <li><b>Par compte et par IP</b> : après {@code maxAttempts} échecs consécutifs (5 par défaut) pour un email
 *   depuis une adresse IP, ce couple est bloqué pendant {@code lockDuration} (15 minutes par défaut), même avec le
 *   bon mot de passe. Depuis une autre adresse, le titulaire se connecte normalement : connaître un email ne
 *   suffit plus à bloquer son compte.</li>
 *   <li><b>Par IP</b> : au-delà de {@code ipMaxFailures} échecs (20 par défaut), tous emails confondus, dans une
 *   fenêtre fixe {@code ipWindow} (15 minutes), l'adresse est bloquée pendant {@code lockDuration} (essais d'une
 *   liste de comptes depuis une même machine). Une connexion réussie ne remet pas ce compteur à zéro.</li>
 * </ul>
 * L'adresse IP est {@code request.getRemoteAddr()} (en-tête X-Forwarded-For écrasé par Nginx).
 */
@Service
public class LoginAttemptService {

    /** Durée de conservation d'un compteur de compte sans nouvel échec. */
    static final Duration RETENTION = Duration.ofDays(1);

    private final MongoTemplate mongo;
    private final Clock clock;
    private final int maxAttempts;
    private final Duration lockDuration;
    private final int ipMaxFailures;
    private final Duration ipWindow;

    public LoginAttemptService(MongoTemplate mongo, Clock clock,
                               @Value("${app.login.max-attempts:5}") int maxAttempts,
                               @Value("${app.login.lock-duration:PT15M}") Duration lockDuration,
                               @Value("${app.login.ip-max-failures:20}") int ipMaxFailures,
                               @Value("${app.login.ip-window:PT15M}") Duration ipWindow) {
        if (maxAttempts < 1 || lockDuration.isNegative() || lockDuration.isZero()) {
            throw new IllegalStateException("LOGIN_MAX_ATTEMPTS and LOGIN_LOCK_DURATION must be positive.");
        }
        if (ipMaxFailures < 1 || ipWindow.isNegative() || ipWindow.isZero()) {
            throw new IllegalStateException("LOGIN_IP_MAX_FAILURES and LOGIN_IP_WINDOW must be positive.");
        }
        this.mongo = mongo;
        this.clock = clock;
        this.maxAttempts = maxAttempts;
        this.lockDuration = lockDuration;
        this.ipMaxFailures = ipMaxFailures;
        this.ipWindow = ipWindow;
    }

    /** Identifiant du compteur d'un email (normalisé) depuis une adresse IP. */
    public static String accountKey(String email, String ip) {
        return "acct|" + ip + "|" + email;
    }

    /** Identifiant du compteur d'une adresse IP. */
    public static String ipKey(String ip) {
        return "ip|" + ip;
    }

    /** Blocage en cours pour ce couple email/IP ou pour l'adresse IP (le plus long), vide sinon. 1 lecture. */
    public Optional<AccountLockedException> currentLock(String email, String ip) {
        Instant now = Instant.now(clock);
        String accountKey = accountKey(email, ip);
        AccountLockedException lock = null;
        Query query = Query.query(Criteria.where("_id").in(List.of(accountKey, ipKey(ip))));
        for (LoginAttempt attempt : mongo.find(query, LoginAttempt.class)) {
            Instant until = attempt.getLockedUntil();
            if (until == null || !until.isAfter(now)) {
                continue;
            }
            Duration remaining = Duration.between(now, until);
            if (lock == null || remaining.compareTo(lock.getRetryAfter()) > 0) {
                lock = new AccountLockedException(remaining, attempt.getId().equals(accountKey)
                        ? AccountLockedException.Scope.ACCOUNT : AccountLockedException.Scope.NETWORK);
            }
        }
        return Optional.ofNullable(lock);
    }

    public Duration lockDuration() {
        return lockDuration;
    }

    /** Enregistre un échec (compte+IP et IP) ; renvoie le blocage qu'il déclenche, s'il y en a un. */
    public Optional<AccountLockedException> recordFailure(String email, String ip) {
        Instant now = Instant.now(clock);
        boolean accountLocked = recordAccountFailure(email, ip, now);
        boolean ipLocked = recordIpFailure(ip, now);
        if (accountLocked) {
            return Optional.of(new AccountLockedException(lockDuration, AccountLockedException.Scope.ACCOUNT));
        }
        return ipLocked
                ? Optional.of(new AccountLockedException(lockDuration, AccountLockedException.Scope.NETWORK))
                : Optional.empty();
    }

    private boolean recordAccountFailure(String email, String ip, Instant now) {
        String key = accountKey(email, ip);
        LoginAttempt attempt = upsert(Query.query(Criteria.where("_id").is(key)),
                new Update().inc("failures", 1).set("email", email).set("expiresAt", now.plus(RETENTION)));
        if (attempt == null || attempt.getFailures() < maxAttempts) {
            return false;
        }
        Instant until = now.plus(lockDuration);
        mongo.updateFirst(Query.query(Criteria.where("_id").is(key)),
                new Update().set("failures", 0).set("lockedUntil", until).set("expiresAt", until.plus(RETENTION)),
                LoginAttempt.class);
        return true;
    }

    private boolean recordIpFailure(String ip, Instant now) {
        String key = ipKey(ip);
        // Fenêtre (ou blocage) écoulée : l'index TTL ne passe qu'environ toutes les minutes, on repart de zéro.
        mongo.remove(Query.query(Criteria.where("_id").is(key).and("expiresAt").lte(now)), LoginAttempt.class);
        LoginAttempt attempt = upsert(Query.query(Criteria.where("_id").is(key)),
                new Update().inc("failures", 1).setOnInsert("expiresAt", now.plus(ipWindow)));
        if (attempt == null || attempt.getFailures() < ipMaxFailures) {
            return false;
        }
        Instant until = now.plus(lockDuration);
        // Le document disparaît à la fin du blocage : nouvelle fenêtre ensuite.
        mongo.updateFirst(Query.query(Criteria.where("_id").is(key)),
                new Update().set("failures", 0).set("lockedUntil", until).set("expiresAt", until),
                LoginAttempt.class);
        return true;
    }

    private LoginAttempt upsert(Query query, Update update) {
        FindAndModifyOptions options = FindAndModifyOptions.options().upsert(true).returnNew(true);
        try {
            return mongo.findAndModify(query, update, options, LoginAttempt.class);
        } catch (DuplicateKeyException e) {
            // Deux premiers échecs simultanés : l'un a créé le document, l'autre l'incrémente.
            return mongo.findAndModify(query, update, options, LoginAttempt.class);
        }
    }

    /** Connexion réussie depuis cette adresse : les échecs précédents du couple email/IP ne comptent plus. */
    public void recordSuccess(String email, String ip) {
        mongo.remove(Query.query(Criteria.where("_id").is(accountKey(email, ip))), LoginAttempt.class);
    }

    /** Email confirmé par le lien reçu (le titulaire a prouvé l'accès à sa boîte) : tous ses blocages sont levés. */
    public void clearAccount(String email) {
        mongo.remove(Query.query(Criteria.where("email").is(email)), LoginAttempt.class);
    }
}
