package com.learnai.reminder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.learnai.reminder.ReviewReminderPlan.Outcome;
import com.learnai.reminder.ReviewReminderPlan.Preferences;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** Story #32 : décision pure du rappel de révision (heure locale, une fois par jour, déjà révisé, rien de dû). */
class ReviewReminderPlanTest {

    private static final ZoneId PARIS = ZoneId.of("Europe/Paris");
    /** 18:30 à Paris (17:30 UTC). */
    private static final Instant EVENING = Instant.parse("2026-12-10T17:30:00Z");
    private static final Preferences AT_18 = new Preferences(true, 18);

    private static Outcome decide(Preferences p, Instant now, String sentDay, Instant sentAt, boolean reviewed,
                                  int due) {
        return ReviewReminderPlan.decide(p, now, PARIS, sentDay, sentAt, () -> reviewed, () -> due);
    }

    @Test
    void aReminderIsSentOnceTheChosenLocalHourIsReachedAndCardsAreDue() {
        assertThat(decide(AT_18, EVENING, null, null, false, 3)).isEqualTo(Outcome.SEND);
        // 17:30 à Paris : trop tôt, même si 18 h UTC... n'est pas l'heure de l'apprenant.
        assertThat(decide(AT_18, Instant.parse("2026-12-10T16:30:00Z"), null, null, false, 3))
                .isEqualTo(Outcome.TOO_EARLY);
        // Rattrapage plus tard dans la soirée (tâche arrêtée à 18 h) : envoyé.
        assertThat(decide(AT_18, Instant.parse("2026-12-10T22:59:00Z"), null, null, false, 3))
                .isEqualTo(Outcome.SEND);
    }

    @Test
    void atMostOneReminderADayEvenWhenTheTimeZoneChanges() {
        assertThat(decide(AT_18, EVENING, "2026-12-10", EVENING.minusSeconds(60), false, 3))
                .isEqualTo(Outcome.ALREADY_SENT);
        // Jour suivant : de nouveau.
        assertThat(decide(AT_18, EVENING.plus(Duration.ofDays(1)), "2026-12-10", EVENING, false, 3))
                .isEqualTo(Outcome.SEND);
        // Autre jour civil (changement de fuseau) mais moins de 12 h après : pas de second rappel.
        // (rappel parti 1 h plus tôt dans l'ancien fuseau, où l'on était encore le 9).
        assertThat(decide(AT_18, EVENING, "2026-12-09", EVENING.minus(Duration.ofHours(1)), false, 3))
                .isEqualTo(Outcome.ALREADY_SENT);
    }

    @Test
    void noReminderWhenTheLearnerHasAlreadyReviewedOrNothingIsDue() {
        assertThat(decide(AT_18, EVENING, null, null, true, 3)).isEqualTo(Outcome.ALREADY_REVIEWED);
        assertThat(decide(AT_18, EVENING, null, null, false, 0)).isEqualTo(Outcome.NOTHING_DUE);
    }

    @Test
    void disabledRemindersAreNeverSentAndTheDatabaseIsNotReadNeedlessly() {
        AtomicInteger reads = new AtomicInteger();
        Outcome outcome = ReviewReminderPlan.decide(new Preferences(false, 18), EVENING, PARIS, null, null,
                () -> reads.incrementAndGet() > 0, () -> reads.incrementAndGet());
        assertThat(outcome).isEqualTo(Outcome.DISABLED);
        assertThat(ReviewReminderPlan.decide(AT_18, EVENING.minus(Duration.ofHours(2)), PARIS, null, null,
                () -> reads.incrementAndGet() > 0, () -> reads.incrementAndGet())).isEqualTo(Outcome.TOO_EARLY);
        assertThat(reads).hasValue(0);
        // Déjà révisé : les cartes dues ne sont pas comptées.
        assertThat(ReviewReminderPlan.decide(AT_18, EVENING, PARIS, null, null, () -> true,
                () -> reads.incrementAndGet())).isEqualTo(Outcome.ALREADY_REVIEWED);
        assertThat(reads).hasValue(0);
    }

    @Test
    void storedPreferencesFallBackToDefaults() {
        assertThat(Preferences.of(null, null)).isEqualTo(new Preferences(false, ReviewReminderPlan.DEFAULT_HOUR));
        assertThat(Preferences.of(true, 99)).isEqualTo(new Preferences(true, 18));
        assertThat(Preferences.of(true, 0)).isEqualTo(new Preferences(true, 0));
        assertThatThrownBy(() -> new Preferences(true, 24)).isInstanceOf(IllegalArgumentException.class);
    }
}
