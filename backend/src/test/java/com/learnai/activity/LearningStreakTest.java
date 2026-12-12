package com.learnai.activity;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.Test;

class LearningStreakTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 6);

    private static LocalDate daysAgo(int n) {
        return TODAY.minusDays(n);
    }

    @Test
    void noActivityMeansNoStreak() {
        LearningStreak streak = LearningStreak.of(List.of(), TODAY);
        assertThat(streak.current()).isZero();
        assertThat(streak.longest()).isZero();
        assertThat(streak.activeToday()).isFalse();
        assertThat(streak.totalActiveDays()).isZero();
        assertThat(streak.lastActiveDay()).isNull();
        assertThat(streak.week()).hasSize(7).noneMatch(LearningStreak.DayActivity::active);
        assertThat(streak.week().get(6).day()).isEqualTo(TODAY);
    }

    @Test
    void consecutiveDaysEndingTodayAreCounted() {
        LearningStreak streak = LearningStreak.of(List.of(TODAY, daysAgo(1), daysAgo(2), daysAgo(4)), TODAY);
        assertThat(streak.current()).isEqualTo(3);
        assertThat(streak.activeToday()).isTrue();
        assertThat(streak.longest()).isEqualTo(3);
        assertThat(streak.totalActiveDays()).isEqualTo(4);
        assertThat(streak.week()).extracting(LearningStreak.DayActivity::active)
                .containsExactly(false, false, true, false, true, true, true);
    }

    @Test
    void aStreakEndingYesterdayIsStillAliveUntilTheEndOfToday() {
        LearningStreak streak = LearningStreak.of(List.of(daysAgo(1), daysAgo(2)), TODAY);
        assertThat(streak.current()).isEqualTo(2);
        assertThat(streak.activeToday()).isFalse();
        assertThat(streak.lastActiveDay()).isEqualTo(daysAgo(1));
    }

    @Test
    void aMissedDayBreaksTheStreakButTheLongestIsKept() {
        LearningStreak streak = LearningStreak.of(
                List.of(daysAgo(2), daysAgo(10), daysAgo(11), daysAgo(12), daysAgo(13)), TODAY);
        assertThat(streak.current()).isZero();
        assertThat(streak.longest()).isEqualTo(4);
    }

    @Test
    void duplicatesAndFutureDaysAreIgnored() {
        LearningStreak streak = LearningStreak.of(List.of(TODAY, TODAY, TODAY.plusDays(1)), TODAY);
        assertThat(streak.current()).isEqualTo(1);
        assertThat(streak.totalActiveDays()).isEqualTo(1);
        assertThat(streak.lastActiveDay()).isEqualTo(TODAY);
    }

    /** Story #113 : le dernier jour reconstitué depuis des traces partielles est signalé (jamais dans le futur). */
    @Test
    void theLastRebuiltDayIsReported() {
        assertThat(LearningStreak.of(List.of(daysAgo(3)), TODAY).rebuiltUntil()).isNull();
        assertThat(LearningStreak.of(List.of(daysAgo(3)), TODAY, daysAgo(3)).rebuiltUntil()).isEqualTo(daysAgo(3));
        assertThat(LearningStreak.of(List.of(), TODAY, TODAY.plusDays(1)).rebuiltUntil()).isNull();
    }

    // ---- Story #62 : jours qui comptent, changements de jour et de fuseau ----

    private static final ZoneId PARIS = ZoneId.of("Europe/Paris");
    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");
    private static final ZoneId TOKYO = ZoneId.of("Asia/Tokyo");

    private static Instant at(String localDateTime, ZoneId zone) {
        return LocalDateTime.parse(localDateTime).atZone(zone).toInstant();
    }

    /** Jour d'une action = date civile du fuseau de l'apprenant au moment de l'action (comme LearningActivity). */
    private static LocalDate dayOf(Instant action, ZoneId zone) {
        return LocalDate.ofInstant(action, zone);
    }

    @Test
    void onlyReviewsAndFinishedSectionsCountForTheStreak() {
        assertThat(LearningStreak.counts(List.of("FLASHCARD_REVIEW"))).isTrue();
        assertThat(LearningStreak.counts(List.of("REVIEW_QUIZ_ANSWER"))).isTrue();
        assertThat(LearningStreak.counts(List.of("RECALL_ANSWER"))).isTrue();
        assertThat(LearningStreak.counts(List.of("EXAM_ATTEMPT"))).isTrue();
        assertThat(LearningStreak.counts(List.of("SECTION_READ", "SECTION_COMPLETED"))).isTrue();
        assertThat(LearningStreak.counts(List.of("SECTION_READ", "RECALL_SKIP"))).isFalse();
        assertThat(LearningStreak.counts(List.of("UNKNOWN_KIND"))).isFalse();
        assertThat(LearningStreak.counts(List.of())).isFalse();
        assertThat(LearningStreak.counts(null)).isFalse();
        assertThat(LearningStreak.STREAK_KINDS).doesNotContain(ActivityKind.SECTION_READ, ActivityKind.RECALL_SKIP);
    }

    @Test
    void twoActionsAroundLocalMidnightMakeTwoDaysAndTheStreakGrowsByOne() {
        Instant beforeMidnight = at("2026-12-05T23:50", PARIS);
        Instant afterMidnight = at("2026-12-06T00:10", PARIS);
        LearningStreak streak = LearningStreak.at(
                List.of(dayOf(beforeMidnight, PARIS), dayOf(afterMidnight, PARIS)), afterMidnight, PARIS);
        assertThat(streak.current()).isEqualTo(2);
        assertThat(streak.activeToday()).isTrue();

        // Les deux mêmes instants vus de New York tombent le même jour : un seul jour, série de 1.
        LearningStreak sameDay = LearningStreak.at(
                List.of(dayOf(beforeMidnight, NEW_YORK), dayOf(afterMidnight, NEW_YORK)), afterMidnight, NEW_YORK);
        assertThat(sameDay.current()).isEqualTo(1);
        assertThat(sameDay.totalActiveDays()).isEqualTo(1);
    }

    @Test
    void theStreakIsKeptUntilTheEndOfTheNextDayThenResetAfterADayWithoutActivity() {
        List<LocalDate> days = List.of(LocalDate.of(2026, 12, 4), LocalDate.of(2026, 12, 5));
        // Le lendemain, rien fait encore : série en cours, à prolonger.
        LearningStreak nextDay = LearningStreak.at(days, at("2026-12-06T23:59:59", PARIS), PARIS);
        assertThat(nextDay.current()).isEqualTo(2);
        assertThat(nextDay.activeToday()).isFalse();
        // Un jour entier sans activité (le 6) : remise à zéro dès minuit, le meilleur score est gardé.
        LearningStreak reset = LearningStreak.at(days, at("2026-12-07T00:00", PARIS), PARIS);
        assertThat(reset.current()).isZero();
        assertThat(reset.longest()).isEqualTo(2);
        // Une nouvelle activité repart de 1.
        LearningStreak again = LearningStreak.at(List.of(LocalDate.of(2026, 12, 4), LocalDate.of(2026, 12, 5),
                LocalDate.of(2026, 12, 7)), at("2026-12-07T08:00", PARIS), PARIS);
        assertThat(again.current()).isEqualTo(1);
    }

    @Test
    void theDaylightSavingTimeChangeDoesNotBreakTheStreak() {
        // Nuit du 28 au 29 mars 2026 : 23 heures entre deux minuits à Paris.
        Instant saturday = at("2026-03-28T22:00", PARIS);
        Instant sunday = at("2026-03-29T22:00", PARIS);
        Instant monday = at("2026-03-30T00:30", PARIS);
        LearningStreak streak = LearningStreak.at(List.of(dayOf(saturday, PARIS), dayOf(sunday, PARIS),
                dayOf(monday, PARIS)), monday, PARIS);
        assertThat(streak.current()).isEqualTo(3);
    }

    @Test
    void movingToAnotherTimeZoneKeepsTheDaysAlreadyRecordedAndUsesTheNewZoneForToday() {
        // Actions à Tokyo les 4 et 5 décembre (heure locale), puis l'apprenant part à New York.
        List<LocalDate> tokyoDays = List.of(dayOf(at("2026-12-04T09:00", TOKYO), TOKYO),
                dayOf(at("2026-12-05T09:00", TOKYO), TOKYO));
        assertThat(tokyoDays).containsExactly(LocalDate.of(2026, 12, 4), LocalDate.of(2026, 12, 5));
        // Arrivé à New York le 5 au soir (heure locale) : aujourd'hui = le 5, déjà actif.
        Instant arrival = at("2026-12-05T20:00", NEW_YORK);
        LearningStreak inNewYork = LearningStreak.at(tokyoDays, arrival, NEW_YORK);
        assertThat(inNewYork.current()).isEqualTo(2);
        assertThat(inNewYork.activeToday()).isTrue();
        // Une action à New York le 6 (heure locale) prolonge la série.
        Instant nextAction = at("2026-12-06T10:00", NEW_YORK);
        List<LocalDate> all = List.of(tokyoDays.get(0), tokyoDays.get(1), dayOf(nextAction, NEW_YORK));
        assertThat(LearningStreak.at(all, nextAction, NEW_YORK).current()).isEqualTo(3);

        // Retour vers l'ouest : un jour enregistré « en avance » (Tokyo) n'est pas encore « aujourd'hui » à New York
        // et n'est pas compté (jamais de série gonflée), sans casser celle d'hier.
        Instant tokyoMorning = at("2026-12-07T08:00", TOKYO); // = le 6 à 18:00 à New York
        List<LocalDate> ahead = List.of(LocalDate.of(2026, 12, 5), LocalDate.of(2026, 12, 6),
                dayOf(tokyoMorning, TOKYO));
        LearningStreak back = LearningStreak.at(ahead, tokyoMorning, NEW_YORK);
        assertThat(back.current()).isEqualTo(2);
        assertThat(back.lastActiveDay()).isEqualTo(LocalDate.of(2026, 12, 6));
    }
}
