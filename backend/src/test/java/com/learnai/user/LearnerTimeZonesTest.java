package com.learnai.user;

import static org.assertj.core.api.Assertions.assertThat;

import com.learnai.user.LearnerTimeZones.Decision;
import com.learnai.user.LearnerTimeZones.State;
import java.time.Instant;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;

/** Story #99 : un changement de fuseau déclaré par le navigateur n'avance jamais le « jour » de l'apprenant. */
class LearnerTimeZonesTest {

    private static final ZoneId UTC = ZoneId.of("UTC");
    private static final ZoneId PARIS = ZoneId.of("Europe/Paris");
    private static final ZoneId KIRITIMATI = ZoneId.of("Pacific/Kiritimati"); // UTC+14
    private static final ZoneId PAGO = ZoneId.of("Pacific/Pago_Pago"); // UTC-11
    private static final Instant NOW = Instant.parse("2026-12-04T15:00:00Z");

    @Test
    void theFirstDeclarationIsKeptAtOnce() {
        Decision d = LearnerTimeZones.decide(State.NONE, PARIS, NOW, UTC);
        assertThat(d.effective()).isEqualTo(LearnerZone.of(PARIS));
        assertThat(d.next()).isEqualTo(new State("Europe/Paris", null, null, null));
        // sans en-tête ni fuseau retenu : fuseau par défaut, rien à écrire
        assertThat(LearnerTimeZones.decide(State.NONE, null, NOW, UTC)).isEqualTo(new Decision(LearnerZone.of(UTC), null));
    }

    @Test
    void anotherZoneOnlyAppliesFromTheNextDayOfTheCurrentZone() {
        State paris = new State("Europe/Paris", null, null, null);
        Decision d = LearnerTimeZones.decide(paris, KIRITIMATI, NOW, UTC);
        // aujourd'hui reste le jour de Paris (15:00 UTC = 16:00 à Paris ; déjà le 5 à Kiritimati)
        assertThat(d.effective()).isEqualTo(LearnerZone.of(PARIS));
        Instant parisMidnight = Instant.parse("2026-12-04T23:00:00Z");
        assertThat(d.next()).isEqualTo(new State("Europe/Paris", null, "Pacific/Kiritimati", parisMidnight));

        // le même fuseau redemandé ne repousse ni n'avance l'échéance ; rien à écrire
        assertThat(LearnerTimeZones.decide(d.next(), KIRITIMATI, NOW.plusSeconds(3600), UTC).next()).isNull();
        // revenir au fuseau effectif annule l'attente
        assertThat(LearnerTimeZones.decide(d.next(), PARIS, NOW, UTC).next()).isEqualTo(paris);

        // à minuit à Paris, le nouveau fuseau s'applique ; le jour commence à cet instant (pas au minuit local passé)
        LearnerZone after = LearnerTimeZones.effective(d.next(), parisMidnight, UTC);
        assertThat(after).isEqualTo(new LearnerZone(KIRITIMATI, parisMidnight));
        assertThat(after.dayStart(parisMidnight.plusSeconds(60))).isEqualTo(parisMidnight);
        // la déclaration suivante l'inscrit comme fuseau retenu
        assertThat(LearnerTimeZones.decide(d.next(), KIRITIMATI, parisMidnight, UTC).next())
                .isEqualTo(new State("Pacific/Kiritimati", parisMidnight, null, null));
    }

    @Test
    void switchingBackAndForthNeverStartsANewDayEarlier() {
        // Apprenant à Pago Pago (UTC-11) : 15:00 UTC = 04:00 le 4. Il prétend être à Kiritimati (déjà le 5).
        State pago = new State("Pacific/Pago_Pago", null, null, null);
        Instant t = NOW;
        LearnerZone before = LearnerTimeZones.effective(pago, t, UTC);
        Instant endOfDay = before.nextDayStart(t); // 2026-12-05T11:00Z
        for (int hour = 0; hour < 20; hour++) {
            Instant at = t.plusSeconds(hour * 3600L);
            ZoneId claimed = hour % 2 == 0 ? KIRITIMATI : PAGO;
            State current = pago;
            Decision d = LearnerTimeZones.decide(current, claimed, at, UTC);
            if (at.isBefore(endOfDay)) {
                assertThat(d.effective().dayKey(at)).as("hour " + hour).isEqualTo(before.dayKey(at));
                assertThat(d.effective().dayStart(at)).isEqualTo(before.dayStart(at));
            }
        }
    }

    @Test
    void aDayKeyNeverRepeatsAcrossAZoneChange() {
        // Kiritimati -> Pago Pago : à minuit à Kiritimati (le 5), il est encore le 3 à Pago Pago : clé distincte
        // (date ET fuseau), et ce jour très court commence à l'entrée en vigueur, pas au minuit de Pago Pago
        State kiri = new State("Pacific/Kiritimati", null, "Pacific/Pago_Pago", Instant.parse("2026-12-04T10:00:00Z"));
        Instant at = Instant.parse("2026-12-04T10:30:00Z");
        LearnerZone now = LearnerTimeZones.effective(kiri, at, UTC);
        assertThat(now.dayKey(at)).isEqualTo("2026-12-03@Pacific/Pago_Pago");
        assertThat(LearnerZone.of(KIRITIMATI).dayKey(Instant.parse("2026-12-04T09:00:00Z")))
                .isEqualTo("2026-12-04@Pacific/Kiritimati");
        assertThat(now.dayStart(at)).isEqualTo(Instant.parse("2026-12-04T10:00:00Z"));
    }

    @Test
    void anUnknownStoredZoneFallsBackToTheDefault() {
        assertThat(LearnerTimeZones.effective(new State("Mars/Olympus", null, null, null), NOW, UTC))
                .isEqualTo(LearnerZone.of(UTC));
    }

    // --- Story #101 : le changement en attente est affichable ---

    @Test
    void thePendingChangeIsReportedWithoutWritingAnything() {
        State paris = new State("Europe/Paris", null, null, null);
        Instant parisMidnight = Instant.parse("2026-12-04T23:00:00Z");
        // déclaration d'un autre fuseau : annoncé tel qu'il sera enregistré à la prochaine révision
        LearnerTimeZones.Status announced = LearnerTimeZones.status(paris, KIRITIMATI, NOW, UTC);
        assertThat(announced).isEqualTo(new LearnerTimeZones.Status(LearnerZone.of(PARIS), KIRITIMATI, parisMidnight));
        // déjà enregistré, sans en-tête : toujours annoncé jusqu'à son entrée en vigueur
        State waiting = new State("Europe/Paris", null, "Pacific/Kiritimati", parisMidnight);
        assertThat(LearnerTimeZones.status(waiting, null, NOW, UTC).pending()).isEqualTo(KIRITIMATI);
        // en vigueur : plus rien en attente
        LearnerTimeZones.Status applied = LearnerTimeZones.status(waiting, null, parisMidnight, UTC);
        assertThat(applied.effective().zone()).isEqualTo(KIRITIMATI);
        assertThat(applied.pending()).isNull();
        assertThat(applied.pendingFrom()).isNull();
        // même fuseau, première déclaration : rien en attente
        assertThat(LearnerTimeZones.status(paris, PARIS, NOW, UTC).pending()).isNull();
        assertThat(LearnerTimeZones.status(State.NONE, PAGO, NOW, UTC))
                .isEqualTo(new LearnerTimeZones.Status(LearnerZone.of(PAGO), null, null));
    }
}
