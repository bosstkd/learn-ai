package com.learnai.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class JwtServiceTest {

    private static final String SECRET = "x".repeat(32);

    @Test
    void generatedTokenIsVerified() {
        JwtService jwt = new JwtService(SECRET, Duration.ofHours(1), Clock.systemUTC());
        assertThat(jwt.verify(jwt.generate("u1", "a@b.co"))).contains("u1");
    }

    @Test
    void expiredOrForeignTokenIsRejected() {
        Clock past = Clock.fixed(Instant.now().minus(Duration.ofDays(2)), ZoneOffset.UTC);
        String expired = new JwtService(SECRET, Duration.ofHours(1), past).generate("u1", "a@b.co");
        JwtService jwt = new JwtService(SECRET, Duration.ofHours(1), Clock.systemUTC());
        assertThat(jwt.verify(expired)).isEmpty();

        String foreign = new JwtService("y".repeat(32), Duration.ofHours(1), Clock.systemUTC()).generate("u1", "a@b.co");
        assertThat(jwt.verify(foreign)).isEmpty();
    }

    @Test
    void tooShortSecretIsRefusedAndBlankSecretFallsBackToRandomKey() {
        assertThatThrownBy(() -> new JwtService("short", Duration.ofHours(1), Clock.systemUTC()))
                .isInstanceOf(IllegalStateException.class);
        JwtService random = new JwtService("", Duration.ofHours(1), Clock.systemUTC());
        assertThat(random.verify(random.generate("u1", "a@b.co"))).contains("u1");
    }

    @Test
    void tokenIsRenewedOnlyOnceOlderThanRenewDelay() {
        Instant now = Instant.parse("2026-01-10T12:00:00Z");
        Clock clock = Clock.fixed(now, ZoneOffset.UTC);
        JwtService jwt = new JwtService(SECRET, Duration.ofDays(7), Duration.ofHours(1), clock);

        JwtService.Session fresh = new JwtService.Session("u1", "a@b.co", now.minus(Duration.ofMinutes(59)), "s1");
        assertThat(jwt.renewIfStale(fresh)).isEmpty();

        JwtService.Session stale = new JwtService.Session("u1", "a@b.co", now.minus(Duration.ofHours(2)), "s1");
        JwtService.IssuedToken issued = jwt.renewIfStale(stale).orElseThrow();
        assertThat(issued.expiresAt()).isEqualTo(now.plus(Duration.ofDays(7)));
        String renewed = issued.token();
        JwtService.Session parsed = jwt.parse(renewed).orElseThrow();
        assertThat(parsed.userId()).isEqualTo("u1");
        assertThat(parsed.email()).isEqualTo("a@b.co");
        assertThat(parsed.issuedAt()).isEqualTo(now);
        assertThat(parsed.sessionId()).as("la session est conservée au renouvellement").isEqualTo("s1");
    }

    @Test
    void tokenExpiresAfterTtlWithoutActivity() {
        Instant issued = Instant.parse("2026-01-01T00:00:00Z");
        String token = new JwtService(SECRET, Duration.ofDays(7), Duration.ofHours(1), Clock.fixed(issued, ZoneOffset.UTC))
                .generate("u1", "a@b.co");
        JwtService sixDaysLater = new JwtService(SECRET, Duration.ofDays(7), Duration.ofHours(1),
                Clock.fixed(issued.plus(Duration.ofDays(6)), ZoneOffset.UTC));
        JwtService eightDaysLater = new JwtService(SECRET, Duration.ofDays(7), Duration.ofHours(1),
                Clock.fixed(issued.plus(Duration.ofDays(8)), ZoneOffset.UTC));
        assertThat(sixDaysLater.verify(token)).contains("u1");
        assertThat(eightDaysLater.verify(token)).isEmpty();
    }

    @Test
    void renewDelayMustBeShorterThanTtl() {
        assertThatThrownBy(() -> new JwtService(SECRET, Duration.ofHours(1), Duration.ofHours(2), Clock.systemUTC()))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void continuouslyRenewedSessionEndsThirtyDaysAfterLogin() {
        Instant login = Instant.parse("2026-01-01T00:00:00Z");
        String token = new JwtService(SECRET, Duration.ofDays(7), Duration.ofHours(1), Clock.fixed(login, ZoneOffset.UTC))
                .generate("u1", "a@b.co");
        int day = 0;
        // Activité quotidienne : le jeton est renouvelé chaque jour... jusqu'à la limite absolue.
        while (true) {
            day++;
            JwtService at = new JwtService(SECRET, Duration.ofDays(7), Duration.ofHours(1),
                    Clock.fixed(login.plus(Duration.ofDays(day)), ZoneOffset.UTC));
            java.util.Optional<JwtService.Session> session = at.parse(token);
            if (session.isEmpty()) {
                break;
            }
            assertThat(session.get().startedAt()).isEqualTo(login);
            token = at.renewIfStale(session.get()).map(JwtService.IssuedToken::token).orElse(token);
            assertThat(day).isLessThan(31);
        }
        assertThat(day).as("first refused day").isEqualTo(30);
    }

    @Test
    void maxSessionAgeIsConfigurableButNotShorterThanTtl() {
        Instant now = Instant.parse("2026-01-10T12:00:00Z");
        JwtService jwt = new JwtService(SECRET, Duration.ofDays(7), Duration.ofHours(1), Duration.ofDays(10),
                Clock.fixed(now, ZoneOffset.UTC));
        JwtService.IssuedToken issued = jwt.issue("u1", "a@b.co", "s1", now.minus(Duration.ofDays(9)));
        assertThat(issued.expiresAt()).isEqualTo(now.plus(Duration.ofDays(1)));
        assertThat(jwt.parse(issued.token()).orElseThrow().expiresAt()).isEqualTo(issued.expiresAt());
        assertThatThrownBy(() -> new JwtService(SECRET, Duration.ofDays(7), Duration.ofHours(1), Duration.ofDays(6),
                Clock.systemUTC())).isInstanceOf(IllegalStateException.class);
    }
}
