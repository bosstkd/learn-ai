package com.learnai.auth;

import java.time.Clock;
import java.time.Instant;
import org.springframework.stereotype.Service;

/** Révocation des sessions à la déconnexion (liste de refus des {@code sid}). */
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
     * Ferme la session portée par ce jeton, s'il est valide. Tout jeton de la même session
     * (y compris renouvelé) expire au plus tard {@code ttl} après maintenant : le refus est gardé jusque-là.
     */
    public void revoke(String token) {
        if (token == null) {
            return;
        }
        jwtService.parse(token).ifPresent(session -> repository.save(
                new RevokedSession(session.sessionId(), Instant.now(clock).plus(jwtService.ttl()))));
    }

    public boolean isRevoked(String sessionId) {
        return repository.existsById(sessionId);
    }
}
