package com.learnai.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Cache mémoire des révocations : plus une lecture de {@code revoked_sessions} par requête authentifiée. */
class SessionServiceCacheTest {

    /** Horloge réglable. */
    static final class MutableClock extends Clock {
        Instant now = Instant.parse("2026-12-01T10:00:00Z");

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    private final MutableClock clock = new MutableClock();
    private RevokedSessionRepository repository;
    private JwtService.Session session;

    @BeforeEach
    void setUp() {
        repository = mock(RevokedSessionRepository.class);
        when(repository.findAllById(anyIterable())).thenReturn(List.of());
        when(repository.save(any())).thenAnswer(call -> call.getArgument(0));
        session = new JwtService.Session("u1", "ada@example.com", clock.now, "sid-1");
    }

    private SessionService service(Duration ttl) {
        return new SessionService(repository, mock(JwtService.class), clock, ttl);
    }

    @Test
    void aSessionIsReadFromMongoAtMostOncePerTtl() {
        SessionService service = service(Duration.ofSeconds(30));

        for (int i = 0; i < 10; i++) {
            assertThat(service.isRevoked(session)).isFalse();
        }
        verify(repository, times(1)).findAllById(anyIterable());

        clock.now = clock.now.plusSeconds(31);
        assertThat(service.isRevoked(session)).isFalse();
        verify(repository, times(2)).findAllById(anyIterable());
    }

    @Test
    void aRevocationFromAnotherInstanceIsSeenOnceTheTtlHasElapsed() {
        SessionService service = service(Duration.ofSeconds(30));
        assertThat(service.isRevoked(session)).isFalse();

        when(repository.findAllById(anyIterable()))
                .thenReturn(List.of(new RevokedSession("sid-1", clock.now.plusSeconds(3600))));
        clock.now = clock.now.plusSeconds(10);
        assertThat(service.isRevoked(session)).isFalse(); // encore en cache
        clock.now = clock.now.plusSeconds(21);
        assertThat(service.isRevoked(session)).isTrue();
    }

    @Test
    void revokeAllOnThisInstanceIsEffectiveImmediatelyDespiteTheCache() {
        SessionService service = service(Duration.ofMinutes(5));
        assertThat(service.isRevoked(session)).isFalse();

        clock.now = clock.now.plusSeconds(1);
        service.revokeAll("u1");

        assertThat(service.isRevoked(session)).isTrue();
        verify(repository, times(1)).findAllById(anyIterable());
        // Une session ouverte après reste valide.
        JwtService.Session later = new JwtService.Session("u1", "ada@example.com", clock.now.plusSeconds(1), "sid-2");
        assertThat(service.isRevoked(later)).isFalse();
    }

    @Test
    void zeroTtlDisablesTheCache() {
        SessionService service = service(Duration.ZERO);
        service.isRevoked(session);
        service.isRevoked(session);
        verify(repository, times(2)).findAllById(anyIterable());
    }

    @Test
    void anOlderReadDoesNotOverwriteARevocationRecordedMeanwhile() {
        SessionService service = service(Duration.ofMinutes(5));
        // Lecture lente : la révocation de tous les appareils est enregistrée pendant qu'elle est en cours.
        when(repository.findAllById(anyIterable())).thenAnswer(call -> {
            clock.now = clock.now.plusMillis(5);
            service.revokeAll("u1");
            return List.of();
        });
        assertThat(service.isRevoked(session)).isTrue();
        when(repository.findAllById(anyIterable())).thenReturn(List.of());
        assertThat(service.isRevoked(session)).isTrue();
    }
}
