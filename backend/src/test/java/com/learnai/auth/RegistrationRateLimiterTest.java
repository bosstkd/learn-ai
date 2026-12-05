package com.learnai.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import org.junit.jupiter.api.Test;

/** Story #105 : la limite commune des nouveaux visiteurs n'est jamais plus basse que la limite ordinaire. */
class RegistrationRateLimiterTest {

    @Test
    void theLimitOfNewVisitorsIsAtLeastTheOrdinaryLimit() {
        Clock clock = Clock.systemUTC();
        Duration hour = Duration.ofHours(1);
        assertThat(new RegistrationRateLimiter(null, clock, 10, hour, 200, 30).newVisitorsMaxAttempts()).isEqualTo(30);
        assertThat(new RegistrationRateLimiter(null, clock, 50, hour, 200, 30).newVisitorsMaxAttempts()).isEqualTo(50);
        // Constructeurs historiques : nouveaux visiteurs limités comme les autres navigateurs.
        assertThat(new RegistrationRateLimiter(null, clock, 10, hour).newVisitorsMaxAttempts()).isEqualTo(10);
    }
}
