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
}
