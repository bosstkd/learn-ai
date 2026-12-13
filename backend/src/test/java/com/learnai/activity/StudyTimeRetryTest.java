package com.learnai.activity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.learnai.user.LearnerTimeZones;
import com.learnai.user.LearnerZone;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

/** Story #157 : le temps déjà crédité dont l'écriture échoue (base indisponible) est réécrit, jamais perdu. */
class StudyTimeRetryTest {

    private static final Instant NOW = Instant.parse("2026-12-07T10:00:00Z");

    @Test
    void aFailedWriteIsKeptAndRewrittenInTheDayOfTheAction() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        LearnerTimeZones zones = mock(LearnerTimeZones.class);
        when(zones.cachedZone("u")).thenReturn(LearnerZone.of(ZoneId.of("Europe/Paris")));
        when(mongo.upsert(any(Query.class), any(Update.class), eq(StudyTimeEntry.class)))
                .thenThrow(new DataAccessResourceFailureException("down"))
                .thenThrow(new DataAccessResourceFailureException("still down"))
                .thenReturn(null);
        StudyTime studyTime = new StudyTime(mongo, zones, Clock.fixed(NOW, ZoneOffset.UTC));

        studyTime.credit("u", StudySource.EXAM, "python-basics", Duration.ofMinutes(4)); // jamais d'exception
        assertThat(studyTime.pendingCount()).isEqualTo(1);
        assertThat(studyTime.retryPending()).isZero(); // base toujours indisponible : gardé
        assertThat(studyTime.pendingCount()).isEqualTo(1);
        assertThat(studyTime.retryPending()).isEqualTo(1);
        assertThat(studyTime.pendingCount()).isZero();
        verify(mongo, times(3)).upsert(any(Query.class), any(Update.class), eq(StudyTimeEntry.class));
        assertThat(studyTime.retryPending()).isZero();
    }

    @Test
    void theAllowanceLetsASliceResentAfterAFailureBeCreditedButNeverMoreThanTheRealTime() {
        // Dernier crédit il y a 120 s ; la tranche de 60 s envoyée à -60 s a échoué : renvoyée avec la suivante.
        Instant last = NOW.minusSeconds(120);
        StudyTime.Allowance resent = StudyTime.allowance(60, last, NOW);
        assertThat(resent.credited()).isEqualTo(60);
        assertThat(resent.nextAt()).isEqualTo(NOW.minusSeconds(60));
        StudyTime.Allowance current = StudyTime.allowance(60, resent.nextAt(), NOW);
        assertThat(current.credited()).isEqualTo(60);
        assertThat(current.nextAt()).isEqualTo(NOW);
        assertThat(StudyTime.allowance(60, current.nextAt(), NOW).credited()).isZero(); // autre onglet : rien de plus
        // Temps disponible borné à MAX_ALLOWANCE : une longue absence ne crée pas de réserve.
        StudyTime.Allowance afterIdle = StudyTime.allowance(300, NOW.minus(Duration.ofDays(1)), NOW);
        assertThat(afterIdle.credited()).isEqualTo(300);
        assertThat(afterIdle.nextAt()).isEqualTo(NOW.minus(StudyTime.MAX_ALLOWANCE).plusSeconds(300));
        assertThat(StudyTime.allowance(60, null, NOW)).isEqualTo(new StudyTime.Allowance(60, NOW));
        assertThat(StudyTime.allowance(60, NOW.plusSeconds(5), NOW).credited()).isZero();
    }
}
