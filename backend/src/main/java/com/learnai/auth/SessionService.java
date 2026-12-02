package com.learnai.auth;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Révocation des sessions côté serveur (liste de refus, voir {@link RevokedSession}) : déconnexion de la session
 * courante ({@link #revoke}) ou de toutes les sessions d'un utilisateur ({@link #revokeAll}, jeton volé).
 *
 * <p>Cache mémoire de {@code revoked_sessions} ({@code SESSION_REVOCATION_CACHE_TTL}, PT30S par défaut, PT0S =
 * désactivé) : une session déjà vue n'est relue en base qu'une fois par TTL au lieu d'à chaque requête. Les
 * révocations faites par cette instance sont prises en compte immédiatement (cache mis à jour).
 *
 * <p>Plusieurs backends : chaque révocation incrémente ensuite un compteur partagé ({@link RevocationVersions},
 * collection {@code session_revocation_versions}) ; chaque instance relit ce compteur au plus une fois par
 * {@code SESSION_REVOCATION_CHECK_INTERVAL} (PT1S ; PT0S = à chaque requête) et vide son cache s'il a changé (lecture
 * impossible => cache vidé aussi). Une déconnexion faite sur une autre instance est donc prise en compte au plus
 * après cet intervalle, et non plus après le TTL du cache.
 */
@Service
public class SessionService {

    /** Au-delà, les entrées expirées sont purgées (puis tout le cache s'il reste plein). */
    static final int MAX_CACHE_ENTRIES = 50_000;

    /** État connu d'une clé ({@code sid} ou {@code user:<id>}) : absent de la base, ou document lu. */
    private record Cached(RevokedSession revoked, Instant loadedAt) {
    }

    private final RevokedSessionRepository repository;
    private final JwtService jwtService;
    private final Clock clock;
    private final Duration cacheTtl;
    private final Map<String, Cached> cache = new ConcurrentHashMap<>();
    private final RevocationVersions versions;
    private final Duration checkInterval;
    /** Version du compteur partagé à laquelle correspond le cache, et date de sa dernière lecture. */
    private long knownVersion;
    private Instant checkedAt;

    @Autowired
    public SessionService(RevokedSessionRepository repository, JwtService jwtService, Clock clock,
                          @Value("${app.session.revocation-cache-ttl:PT30S}") Duration cacheTtl,
                          RevocationVersions versions,
                          @Value("${app.session.revocation-check-interval:PT1S}") Duration checkInterval) {
        if (cacheTtl.isNegative()) {
            throw new IllegalStateException("SESSION_REVOCATION_CACHE_TTL must not be negative.");
        }
        if (checkInterval.isNegative()) {
            throw new IllegalStateException("SESSION_REVOCATION_CHECK_INTERVAL must not be negative.");
        }
        this.repository = repository;
        this.jwtService = jwtService;
        this.clock = clock;
        this.cacheTtl = cacheTtl;
        this.versions = versions;
        this.checkInterval = checkInterval;
    }

    /** Une seule instance (tests unitaires) : pas de compteur partagé. */
    public SessionService(RevokedSessionRepository repository, JwtService jwtService, Clock clock,
                          Duration cacheTtl) {
        this(repository, jwtService, clock, cacheTtl, RevocationVersions.NONE, Duration.ZERO);
    }

    /**
     * Ferme la session portée par ce jeton, s'il est valide. Tout jeton de la même session (y compris renouvelé)
     * expire au plus tard {@code ttl} après maintenant et à la fin absolue de la session : le refus est gardé
     * jusque-là.
     */
    public void revoke(String token) {
        if (token == null) {
            return;
        }
        jwtService.parse(token).ifPresent(session -> {
            Instant now = Instant.now(clock);
            Instant until = now.plus(jwtService.ttl());
            Instant absolute = jwtService.absoluteExpiry(session.startedAt());
            RevokedSession revoked = repository.save(
                    new RevokedSession(session.sessionId(), until.isBefore(absolute) ? until : absolute));
            remember(session.sessionId(), revoked, now);
            announce();
        });
    }

    /**
     * Ferme toutes les sessions de l'utilisateur ouvertes jusqu'à maintenant, sur tous les appareils (y compris
     * un jeton volé). Le refus est gardé pendant la durée maximale d'une session.
     *
     * @return instant de la révocation (une session ouverte après reste valide)
     */
    public Instant revokeAll(String userId) {
        Instant now = Instant.now(clock);
        String key = RevokedSession.forUser(userId);
        RevokedSession revoked = repository.save(new RevokedSession(key, now.plus(jwtService.maxSessionAge()), now));
        remember(key, revoked, now);
        announce();
        return now;
    }

    /**
     * Vrai si la session a été fermée (déconnexion) ou ouverte avant une déconnexion de tous les appareils.
     * Au plus 1 lecture ({@code findAllById([sid, user:uid])}), aucune si les deux clés sont en cache.
     */
    public boolean isRevoked(JwtService.Session session) {
        String userKey = RevokedSession.forUser(session.userId());
        Instant now = Instant.now(clock);
        synchronizeWithOtherInstances(now);
        Cached bySession = fresh(session.sessionId(), now);
        Cached byUser = fresh(userKey, now);
        if (bySession == null || byUser == null) {
            List<String> missing = new ArrayList<>(2);
            if (bySession == null) {
                missing.add(session.sessionId());
            }
            if (byUser == null) {
                missing.add(userKey);
            }
            RevokedSession sessionDoc = null;
            RevokedSession userDoc = null;
            for (RevokedSession revoked : repository.findAllById(missing)) {
                if (revoked.getId().equals(session.sessionId())) {
                    sessionDoc = revoked;
                } else if (revoked.getId().equals(userKey)) {
                    userDoc = revoked;
                }
            }
            if (bySession == null) {
                bySession = rememberLoaded(session.sessionId(), sessionDoc, now);
            }
            if (byUser == null) {
                byUser = rememberLoaded(userKey, userDoc, now);
            }
        }
        if (bySession.revoked() != null) {
            return true;
        }
        Instant revokedBefore = byUser.revoked() == null ? null : byUser.revoked().getRevokedBefore();
        return revokedBefore != null && !session.startedAt().isAfter(revokedBefore);
    }

    /**
     * Relit le compteur partagé si la dernière lecture date de plus de {@code checkInterval} : changé (révocation
     * par une autre instance) ou illisible => cache vidé.
     */
    private void synchronizeWithOtherInstances(Instant now) {
        if (cacheTtl.isZero()) {
            return;
        }
        synchronized (this) {
            if (checkedAt != null && checkedAt.plus(checkInterval).isAfter(now)) {
                return;
            }
            long version;
            try {
                version = versions.current();
            } catch (RuntimeException e) {
                cache.clear();
                checkedAt = null;
                return;
            }
            if (checkedAt == null || version != knownVersion) {
                cache.clear();
            }
            knownVersion = version;
            checkedAt = now;
        }
    }

    /**
     * Révocation écrite (et déjà dans le cache local) : incrémente le compteur partagé pour les autres instances.
     * Si personne d'autre ne l'a incrémenté entre-temps, le cache local reste valable.
     */
    private void announce() {
        long version = versions.bump();
        synchronized (this) {
            if (checkedAt != null && version == knownVersion + 1) {
                knownVersion = version;
            }
        }
    }

    /** Vide le cache (tests qui écrivent directement dans {@code revoked_sessions}). */
    public void clearCache() {
        cache.clear();
    }

    private Cached fresh(String key, Instant now) {
        if (cacheTtl.isZero()) {
            return null;
        }
        Cached cached = cache.get(key);
        return cached != null && cached.loadedAt().plus(cacheTtl).isAfter(now) ? cached : null;
    }

    /**
     * Résultat d'une lecture commencée à {@code loadStartedAt} : une révocation enregistrée entre-temps par cette
     * instance ({@link #revoke}, {@link #revokeAll}) n'est pas écrasée par cette lecture plus ancienne.
     */
    private Cached rememberLoaded(String key, RevokedSession revoked, Instant loadStartedAt) {
        Cached loaded = new Cached(revoked, loadStartedAt);
        if (cacheTtl.isZero()) {
            return loaded;
        }
        ensureCapacity(loadStartedAt);
        Cached kept = cache.merge(key, loaded,
                (existing, candidate) -> existing.loadedAt().isBefore(candidate.loadedAt()) ? candidate : existing);
        return kept.revoked() != null ? kept : loaded;
    }

    private Cached remember(String key, RevokedSession revoked, Instant now) {
        Cached cached = new Cached(revoked, now);
        if (cacheTtl.isZero()) {
            return cached;
        }
        ensureCapacity(now);
        cache.put(key, cached);
        return cached;
    }

    private void ensureCapacity(Instant now) {
        if (cache.size() >= MAX_CACHE_ENTRIES) {
            cache.values().removeIf(c -> !c.loadedAt().plus(cacheTtl).isAfter(now));
            if (cache.size() >= MAX_CACHE_ENTRIES) {
                cache.clear();
            }
        }
    }
}
