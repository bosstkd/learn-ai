package com.learnai.auth;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Révocation des sessions côté serveur (liste de refus, voir {@link RevokedSession}) : déconnexion de la session
 * courante ({@link #revoke}) ou de toutes les sessions d'un utilisateur ({@link #revokeAll}, jeton volé).
 *
 * <p>Cache mémoire de {@code revoked_sessions} ({@code SESSION_REVOCATION_CACHE_TTL}, PT30S par défaut, PT0S =
 * désactivé) : une session déjà vue n'est relue en base qu'une fois par TTL au lieu d'à chaque requête. Les
 * révocations faites par cette instance sont prises en compte immédiatement (cache mis à jour) ; celles d'une
 * autre instance (déploiement à plusieurs backends) le sont au plus tard après le TTL.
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

    public SessionService(RevokedSessionRepository repository, JwtService jwtService, Clock clock,
                          @Value("${app.session.revocation-cache-ttl:PT30S}") Duration cacheTtl) {
        if (cacheTtl.isNegative()) {
            throw new IllegalStateException("SESSION_REVOCATION_CACHE_TTL must not be negative.");
        }
        this.repository = repository;
        this.jwtService = jwtService;
        this.clock = clock;
        this.cacheTtl = cacheTtl;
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
        return now;
    }

    /**
     * Vrai si la session a été fermée (déconnexion) ou ouverte avant une déconnexion de tous les appareils.
     * Au plus 1 lecture ({@code findAllById([sid, user:uid])}), aucune si les deux clés sont en cache.
     */
    public boolean isRevoked(JwtService.Session session) {
        String userKey = RevokedSession.forUser(session.userId());
        Instant now = Instant.now(clock);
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
