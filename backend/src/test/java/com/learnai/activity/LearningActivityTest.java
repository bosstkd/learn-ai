package com.learnai.activity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.learnai.support.MutableClock;
import com.learnai.user.LearnerTimeZones;
import com.learnai.user.LearnerZone;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

/** Story #113 : un échec d'écriture (ou de lecture du fuseau) ne perd plus le jour d'apprentissage. */
class LearningActivityTest {

    private static final ZoneId PARIS = ZoneId.of("Europe/Paris");
    // 23:30 à Paris le 4 : la réécriture a lieu le 5, le jour compté reste le 4.
    private static final Instant LATE = Instant.parse("2026-12-04T22:30:00Z");

    private final MongoTemplate mongo = mock(MongoTemplate.class);
    private final LearnerTimeZones zones = mock(LearnerTimeZones.class);
    private final MutableClock clock = new MutableClock(LATE);
    private final LearningActivity activity = new LearningActivity(mongo, zones, clock);

    private List<String> upsertedIds() {
        ArgumentCaptor<Query> queries = ArgumentCaptor.forClass(Query.class);
        verify(mongo, org.mockito.Mockito.atLeastOnce()).upsert(queries.capture(), any(Update.class),
                eq(LearningDay.class));
        List<String> ids = new ArrayList<>();
        queries.getAllValues().forEach(q -> ids.add(q.getQueryObject().getString("_id")));
        return ids;
    }

    @Test
    void aFailedWriteIsRetriedInTheDayOfTheAction() {
        when(zones.cachedZone("u")).thenReturn(LearnerZone.of(PARIS));
        doThrow(new DataAccessResourceFailureException("down"))
                .doThrow(new DataAccessResourceFailureException("still down"))
                .doReturn(null)
                .when(mongo).upsert(any(Query.class), any(Update.class), eq(LearningDay.class));

        activity.record("u", ActivityKind.EXAM_ATTEMPT); // aucune exception pour l'apprenant
        assertThat(activity.pendingCount()).isEqualTo(1);

        clock.advance(Duration.ofHours(1));
        assertThat(activity.retryPending()).isZero(); // base encore indisponible : gardée
        assertThat(activity.pendingCount()).isEqualTo(1);
        assertThat(activity.retryPending()).isEqualTo(1);
        assertThat(activity.pendingCount()).isZero();
        assertThat(upsertedIds()).containsOnly("u|2026-12-04");
        assertThat(activity.retryPending()).isZero();
    }

    @Test
    void aFailedTimeZoneReadIsRetriedToo() {
        when(zones.cachedZone("u")).thenThrow(new DataAccessResourceFailureException("down"));
        when(zones.zoneOf("u")).thenReturn(PARIS);
        activity.record("u", ActivityKind.SECTION_READ);
        verify(mongo, never()).upsert(any(Query.class), any(Update.class), eq(LearningDay.class));
        assertThat(activity.pendingCount()).isEqualTo(1);

        clock.advance(Duration.ofHours(2));
        assertThat(activity.retryPending()).isEqualTo(1);
        assertThat(upsertedIds()).containsExactly("u|2026-12-04");
    }

    @Test
    void theZoneKnownByTheCallerIsUsedWithoutReadingIt() {
        doReturn(null).when(mongo).upsert(any(Query.class), any(Update.class), eq(LearningDay.class));
        activity.record("u", ActivityKind.FLASHCARD_REVIEW, ZoneId.of("UTC"));
        verify(zones, never()).cachedZone(any());
        verify(zones, never()).zoneOf(any());
        assertThat(upsertedIds()).containsExactly("u|2026-12-04");
        assertThat(activity.pendingCount()).isZero();
    }
}
