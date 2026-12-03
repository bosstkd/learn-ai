package com.learnai.flashcard;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Map;
import org.junit.jupiter.api.Test;

class Sm2Test {

    private static Sm2.State review(Sm2.State state, Rating... ratings) {
        for (Rating r : ratings) {
            state = Sm2.next(state, r);
        }
        return state;
    }

    @Test
    void successfulReviewsFollowTheOneSixThenEaseFactorSequence() {
        Sm2.State s1 = Sm2.next(Sm2.State.NEW, Rating.GOOD);
        assertThat(s1).isEqualTo(new Sm2.State(1, 1, 2.5));
        Sm2.State s2 = Sm2.next(s1, Rating.GOOD);
        assertThat(s2).isEqualTo(new Sm2.State(2, 6, 2.5));
        Sm2.State s3 = Sm2.next(s2, Rating.GOOD);
        assertThat(s3).isEqualTo(new Sm2.State(3, 15, 2.5)); // 6 x 2,5
        assertThat(Sm2.next(s3, Rating.GOOD).intervalDays()).isEqualTo(38); // round(15 x 2,5 = 37,5)
    }

    @Test
    void theRatingChangesTheEaseFactorAsInSm2() {
        assertThat(Sm2.next(Sm2.State.NEW, Rating.EASY).easeFactor()).isEqualTo(2.6);
        assertThat(Sm2.next(Sm2.State.NEW, Rating.GOOD).easeFactor()).isEqualTo(2.5);
        assertThat(Sm2.next(Sm2.State.NEW, Rating.HARD).easeFactor()).isEqualTo(2.36);
        assertThat(Sm2.next(Sm2.State.NEW, Rating.AGAIN).easeFactor()).isEqualTo(1.96);
    }

    @Test
    void easyCardsGrowFasterThanHardOnes() {
        Sm2.State easy = review(Sm2.State.NEW, Rating.EASY, Rating.EASY, Rating.EASY);
        Sm2.State hard = review(Sm2.State.NEW, Rating.HARD, Rating.HARD, Rating.HARD);
        assertThat(easy.intervalDays()).isEqualTo(16); // 6 x 2,7
        assertThat(hard.intervalDays()).isEqualTo(13); // 6 x 2,22
        assertThat(easy.intervalDays()).isGreaterThan(hard.intervalDays());
    }

    @Test
    void againRestartsTheCardWithoutLosingTheHistoryOfTheEaseFactor() {
        Sm2.State learnt = review(Sm2.State.NEW, Rating.GOOD, Rating.GOOD, Rating.GOOD);
        Sm2.State forgotten = Sm2.next(learnt, Rating.AGAIN);
        assertThat(forgotten.repetitions()).isZero();
        assertThat(forgotten.intervalDays()).isEqualTo(1);
        assertThat(forgotten.easeFactor()).isEqualTo(1.96);
        assertThat(Sm2.next(forgotten, Rating.GOOD)).isEqualTo(new Sm2.State(1, 1, 1.96));
    }

    @Test
    void theEaseFactorNeverDropsBelowOnePointThree() {
        Sm2.State s = review(Sm2.State.NEW, Rating.AGAIN, Rating.AGAIN, Rating.AGAIN, Rating.HARD);
        assertThat(s.easeFactor()).isEqualTo(Sm2.MIN_EASE_FACTOR);
    }

    @Test
    void theIntervalIsCapped() {
        Sm2.State s = new Sm2.State(10, 3000, 2.5);
        assertThat(Sm2.next(s, Rating.EASY).intervalDays()).isEqualTo(Sm2.MAX_INTERVAL_DAYS);
    }

    @Test
    void previewGivesTheIntervalOfEachRating() {
        Map<Rating, Integer> preview = Sm2.previewIntervals(new Sm2.State(2, 6, 2.5));
        assertThat(preview).containsExactlyInAnyOrderEntriesOf(Map.of(
                Rating.AGAIN, 1, Rating.HARD, 15, Rating.GOOD, 15, Rating.EASY, 15));
    }

    @Test
    void aCardIsDueAtMidnightOfTheScheduledDayInTheConfiguredZone() {
        Instant evening = Instant.parse("2026-12-03T22:30:00Z");
        assertThat(Sm2.dueAt(evening, 1, ZoneOffset.UTC)).isEqualTo(Instant.parse("2026-12-04T00:00:00Z"));
        // À Paris, 22 h 30 UTC = 23 h 30 le 3 : due le 4 à minuit, heure de Paris.
        assertThat(Sm2.dueAt(evening, 1, ZoneId.of("Europe/Paris"))).isEqualTo(Instant.parse("2026-12-03T23:00:00Z"));
        assertThat(Sm2.dueAt(evening, 6, ZoneOffset.UTC)).isEqualTo(Instant.parse("2026-12-09T00:00:00Z"));
    }

    @Test
    void ratingsAreParsedCaseInsensitively() {
        assertThat(Rating.parse("good")).contains(Rating.GOOD);
        assertThat(Rating.parse(" Easy ")).contains(Rating.EASY);
        assertThat(Rating.parse("perfect")).isEmpty();
        assertThat(Rating.parse(null)).isEmpty();
    }

    /** Story #94 : SM-2 d'origine, une note sous 4 (AGAIN, HARD) fait répéter la carte le jour même. */
    @Test
    void ratingsBelowFourAreRepeatedTheSameDay() {
        assertThat(Sm2.repeatToday(Rating.AGAIN)).isTrue();
        assertThat(Sm2.repeatToday(Rating.HARD)).isTrue();
        assertThat(Sm2.repeatToday(Rating.GOOD)).isFalse();
        assertThat(Sm2.repeatToday(Rating.EASY)).isFalse();
        assertThat(Sm2.previewRepeatIntervals(new Sm2.State(2, 6, 2.36)))
                .containsEntry(Rating.AGAIN, 0).containsEntry(Rating.HARD, 0)
                .containsEntry(Rating.GOOD, 6).containsEntry(Rating.EASY, 6);
        java.time.ZoneId paris = java.time.ZoneId.of("Europe/Paris");
        assertThat(Sm2.endOfDay(java.time.Instant.parse("2026-12-03T23:30:00Z"), paris))
                .isEqualTo(java.time.Instant.parse("2026-12-04T23:00:00Z")); // 0 h 30 à Paris : déjà le 4
        assertThat(Sm2.endOfDay(java.time.Instant.parse("2026-12-03T22:30:00Z"), java.time.ZoneOffset.UTC))
                .isEqualTo(java.time.Instant.parse("2026-12-04T00:00:00Z"));
    }
}
