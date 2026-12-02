package com.learnai.auth;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * Révocation des sessions côté serveur (liste de refus, voir {@link RevokedSession}) : déconnexion de la session
 * courante ({@link #revoke}) ou de toutes les sessions d'un utilisateur ({@link #revokeAll}, jeton volé).
 */
@Service
public class SessionService {

    private final RevokedSessionRepository repository;
    private final JwtService jwtService;
    private final Clock clock;

    public SessionService(RevokedSessionRepository repository, JwtService jwtService, Clock clock) {
        this.repository = repository;
        this.jwtService = jwtService;
        this.clock = clock;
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
            Instant until = Instant.now(clock).plus(jwtService.ttl());
            Instant absolute = jwtService.absoluteExpiry(session.startedAt());
            repository.save(new RevokedSession(session.sessionId(), until.isBefore(absolute) ? until : absolute));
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
        repository.save(new RevokedSession(RevokedSession.forUser(userId), now.plus(jwtService.maxSessionAge()), now));
        return now;
    }

    /** Vrai si la session a été fermée (déconnexion) ou ouverte avant une déconnexion de tous les appareils. */
    public boolean isRevoked(JwtService.Session session) {
        String userKey = RevokedSession.forUser(session.userId());
        for (RevokedSession revoked : repository.findAllById(List.of(session.sessionId(), userKey))) {
            if (revoked.getId().equals(session.sessionId())) {
                return true;
            }
            if (revoked.getId().equals(userKey) && revoked.getRevokedBefore() != null
                    && !session.startedAt().isAfter(revoked.getRevokedBefore())) {
                return true;
            }
        }
        return false;
    }
}
