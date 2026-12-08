package com.learnai.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.learnai.support.MutableClock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.test.util.ReflectionTestUtils;

/** Story #113 : journaliser une action n'ajoute plus une lecture du fuseau à chaque fois. */
class LearnerTimeZonesCacheTest {

    private static final Instant NOW = Instant.parse("2026-12-04T15:00:00Z");

    private static User user(String zone, String pending, Instant pendingAt) {
        User user = new User("ada@example.com", "hash", NOW);
        ReflectionTestUtils.setField(user, "timeZone", zone);
        ReflectionTestUtils.setField(user, "pendingTimeZone", pending);
        ReflectionTestUtils.setField(user, "pendingTimeZoneAt", pendingAt);
        return user;
    }

    @Test
    void theZoneIsReadOnceWithinTheCacheDelayAndAPendingChangeStillAppliesOnTime() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        Instant parisMidnight = Instant.parse("2026-12-04T23:00:00Z");
        when(mongo.findOne(any(Query.class), eq(User.class)))
                .thenReturn(user("Europe/Paris", "Asia/Tokyo", parisMidnight));
        MutableClock clock = new MutableClock(NOW);
        LearnerTimeZones zones = new LearnerTimeZones(mongo, "UTC", clock, Duration.ofMinutes(5));

        assertThat(zones.cachedZone("u").zone()).isEqualTo(ZoneId.of("Europe/Paris"));
        clock.advance(Duration.ofMinutes(4));
        assertThat(zones.cachedZone("u").zone()).isEqualTo(ZoneId.of("Europe/Paris"));
        verify(mongo, times(1)).findOne(any(Query.class), eq(User.class));

        clock.advance(Duration.ofMinutes(2)); // délai écoulé : relu
        zones.cachedZone("u");
        verify(mongo, times(2)).findOne(any(Query.class), eq(User.class));

        // Le changement en attente entre en vigueur à l'heure exacte, même servi par le cache.
        clock.set(parisMidnight.minusSeconds(60));
        zones.cachedZone("u");
        clock.set(parisMidnight.plusSeconds(1));
        assertThat(zones.cachedZone("u").zone()).isEqualTo(ZoneId.of("Asia/Tokyo"));
        verify(mongo, times(3)).findOne(any(Query.class), eq(User.class));
    }

    @Test
    void aDeclarationRecordedHereForgetsTheCachedZoneAndZeroDisablesTheCache() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        when(mongo.findOne(any(Query.class), eq(User.class))).thenReturn(user(null, null, null));
        LearnerTimeZones zones = new LearnerTimeZones(mongo, "UTC", new MutableClock(NOW), Duration.ofMinutes(5));
        assertThat(zones.cachedZone("u").zone()).isEqualTo(ZoneId.of("UTC"));
        zones.remember("u", "Europe/Paris"); // 1re déclaration : écrite, cache oublié
        when(mongo.findOne(any(Query.class), eq(User.class))).thenReturn(user("Europe/Paris", null, null));
        assertThat(zones.cachedZone("u").zone()).isEqualTo(ZoneId.of("Europe/Paris"));

        LearnerTimeZones uncached = new LearnerTimeZones(mongo, "UTC", new MutableClock(NOW));
        uncached.cachedZone("v");
        uncached.cachedZone("v");
        verify(mongo, times(5)).findOne(any(Query.class), eq(User.class)); // 2 + remember + 2 sans cache
    }
}
