package com.learnai.auth;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
 *   bon mot de passe.</li>
 *   <li><b>Par IP</b> : au-delà de {@code ipMaxFailures} échecs (20 par défaut), tous emails confondus, dans une
 *   fenêtre fixe {@code ipWindow} (15 minutes), l'adresse est bloquée pendant {@code lockDuration} (essais d'une
 *   liste de comptes depuis une même machine). Une connexion réussie ne remet pas ce compteur à zéro.</li>
 *   <li><b>Par compte, toutes IP confondues</b> (attaque répartie sur de nombreuses adresses) : au-delà de
 *   {@code accountMaxFailures} échecs (20 par défaut) dans une fenêtre fixe {@code accountWindow} (15 minutes), le
 *   compte est bloqué pendant {@code lockDuration} pour tout appareil inconnu ({@link AccountLockedException.Scope#DISTRIBUTED}).</li>
 *   <li><b>Appareil de confiance</b> ({@link TrustedDevices}, cookie posé par une connexion réussie à ce compte) :
 *   seul compte le compteur de l'appareil ({@code maxAttempts} échecs consécutifs => appareil bloqué
 *   {@code lockDuration}). Les blocages d'IP et de compte ci-dessus ne s'y appliquent pas : le titulaire se
 *   connecte depuis ses appareils habituels malgré une attaque répartie ou un proxy/NAT partagé bloqué, et ses
 *   échecs n'alimentent pas les compteurs partagés.</li>
 * </ul>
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
    private final int accountMaxFailures;
    private final Duration accountWindow;

    public LoginAttemptService(MongoTemplate mongo, Clock clock,
                               @Value("${app.login.max-attempts:5}") int maxAttempts,
                               @Value("${app.login.lock-duration:PT15M}") Duration lockDuration,
                               @Value("${app.login.ip-max-failures:20}") int ipMaxFailures,
                               @Value("${app.login.ip-window:PT15M}") Duration ipWindow,
                               @Value("${app.login.account-max-failures:20}") int accountMaxFailures,
                               @Value("${app.login.account-window:PT15M}") Duration accountWindow) {
        if (maxAttempts < 1 || lockDuration.isNegative() || lockDuration.isZero()) {
            throw new IllegalStateException("LOGIN_MAX_ATTEMPTS and LOGIN_LOCK_DURATION must be positive.");
        }
        if (ipMaxFailures < 1 || ipWindow.isNegative() || ipWindow.isZero()) {
            throw new IllegalStateException("LOGIN_IP_MAX_FAILURES and LOGIN_IP_WINDOW must be positive.");
        }
        if (accountMaxFailures < 1 || accountWindow.isNegative() || accountWindow.isZero()) {
            throw new IllegalStateException("LOGIN_ACCOUNT_MAX_FAILURES and LOGIN_ACCOUNT_WINDOW must be positive.");
        }
        this.mongo = mongo;
        this.clock = clock;
        this.maxAttempts = maxAttempts;
        this.lockDuration = lockDuration;
        this.ipMaxFailures = ipMaxFailures;
        this.ipWindow = ipWindow;
        this.accountMaxFailures = accountMaxFailures;
        this.accountWindow = accountWindow;
    }

    /** Identifiant du compteur d'un email (normalisé) depuis une adresse IP. */
    public static String accountKey(String email, String ip) {
        return "acct|" + ip + "|" + email;
    }

    /** Identifiant du compteur d'une adresse IP. */
    public static String ipKey(String ip) {
        return "ip|" + ip;
    }

    /** Identifiant du compteur d'un email, toutes adresses IP confondues (appareils inconnus). */
    public static String accountWideKey(String email) {
        return "all|" + email;
    }

    /** Identifiant du compteur d'un appareil de confiance pour un email. */
    public static String deviceKey(String deviceId, String email) {
        return "dev|" + deviceId + "|" + email;
    }

    /** Blocage en cours pour cet email depuis ce client (le plus long), vide sinon. 1 lecture. */
    public Optional<AccountLockedException> currentLock(String email, LoginClient client) {
        Instant now = Instant.now(clock);
        Map<String, AccountLockedException.Scope> scopes = new LinkedHashMap<>();
        if (client.trusted()) {
            scopes.put(deviceKey(client.trustedDevice(), email), AccountLockedException.Scope.ACCOUNT);
        } else {
            scopes.put(accountKey(email, client.ip()), AccountLockedException.Scope.ACCOUNT);
            if (!client.sharedAddress()) {
                scopes.put(ipKey(client.ip()), AccountLockedException.Scope.NETWORK);
            }
            scopes.put(accountWideKey(email), AccountLockedException.Scope.DISTRIBUTED);
        }
        AccountLockedException lock = null;
        Query query = Query.query(Criteria.where("_id").in(scopes.keySet()));
        for (LoginAttempt attempt : mongo.find(query, LoginAttempt.class)) {
            Instant until = attempt.getLockedUntil();
            if (until == null || !until.isAfter(now)) {
                continue;
            }
            Duration remaining = Duration.between(now, until);
            if (lock == null || remaining.compareTo(lock.getRetryAfter()) > 0) {
                lock = new AccountLockedException(remaining, scopes.get(attempt.getId()));
            }
        }
        return Optional.ofNullable(lock);
    }

    public Duration lockDuration() {
        return lockDuration;
    }

    /** Enregistre un échec ; renvoie le blocage qu'il déclenche, s'il y en a un. */
    public Optional<AccountLockedException> recordFailure(String email, LoginClient client) {
        Instant now = Instant.now(clock);
        if (client.trusted()) {
            return recordConsecutiveFailure(deviceKey(client.trustedDevice(), email), email, now)
                    ? Optional.of(new AccountLockedException(lockDuration, AccountLockedException.Scope.ACCOUNT))
                    : Optional.empty();
        }
        boolean accountLocked = recordConsecutiveFailure(accountKey(email, client.ip()), email, now);
        // Adresse partagée par tous les visiteurs (proxy sans X-Forwarded-For) : pas de blocage de l'adresse.
        boolean ipLocked = !client.sharedAddress()
                && recordWindowFailure(ipKey(client.ip()), null, ipMaxFailures, ipWindow, now);
        boolean distributedLocked = recordWindowFailure(accountWideKey(email), email, accountMaxFailures,
                accountWindow, now);
        if (accountLocked) {
            return Optional.of(new AccountLockedException(lockDuration, AccountLockedException.Scope.ACCOUNT));
        }
        if (ipLocked) {
            return Optional.of(new AccountLockedException(lockDuration, AccountLockedException.Scope.NETWORK));
        }
        return distributedLocked
                ? Optional.of(new AccountLockedException(lockDuration, AccountLockedException.Scope.DISTRIBUTED))
                : Optional.empty();
    }

    /** Échecs consécutifs (compte+IP, appareil) : {@code maxAttempts} => blocage, compteur remis à zéro. */
    private boolean recordConsecutiveFailure(String key, String email, Instant now) {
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

    /** Échecs dans une fenêtre fixe (IP, compte toutes IP) : {@code max} => blocage jusqu'à la fin duquel le document vit. */
    private boolean recordWindowFailure(String key, String email, int max, Duration window, Instant now) {
        // Fenêtre (ou blocage) écoulée : l'index TTL ne passe qu'environ toutes les minutes, on repart de zéro.
        mongo.remove(Query.query(Criteria.where("_id").is(key).and("expiresAt").lte(now)), LoginAttempt.class);
        Update update = new Update().inc("failures", 1).setOnInsert("expiresAt", now.plus(window));
        if (email != null) {
            update.set("email", email);
        }
        LoginAttempt attempt = upsert(Query.query(Criteria.where("_id").is(key)), update);
        if (attempt == null || attempt.getFailures() < max) {
            return false;
        }
        if (attempt.getLockedUntil() != null && attempt.getLockedUntil().isAfter(now)) {
            return false; // déjà bloqué (échec concurrent)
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

    /**
     * Connexion réussie : les échecs précédents du couple email/IP et de l'appareil ne comptent plus (les compteurs
     * d'IP et de compte toutes IP, en fenêtre fixe, sont conservés).
     */
    public void recordSuccess(String email, LoginClient client) {
        List<String> keys = client.trusted()
                ? List.of(accountKey(email, client.ip()), deviceKey(client.trustedDevice(), email))
                : List.of(accountKey(email, client.ip()));
        mongo.remove(Query.query(Criteria.where("_id").in(keys)), LoginAttempt.class);
    }

    /** Email confirmé par le lien reçu (le titulaire a prouvé l'accès à sa boîte) : tous ses blocages sont levés. */
    public void clearAccount(String email) {
        mongo.remove(Query.query(Criteria.where("email").is(email)), LoginAttempt.class);
    }
}
