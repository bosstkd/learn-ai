package com.learnai.flashcard;

import static org.assertj.core.api.Assertions.assertThat;

import com.learnai.exam.ExamDefinition;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class FlashcardDeckTest {

    private static final Instant NOW = Instant.parse("2026-12-03T10:00:00Z");

    private static Flashcard card(String course, String question, int position) {
        return new Flashcard(Flashcard.idOf(course, question), course, question, position, "Q " + question,
                "A " + question, "E");
    }

    private static ReviewState state(Flashcard card, Instant dueAt) {
        return new ReviewState(ReviewState.key("u", card.id()), "u", card.id(), card.courseId(), 1, 1, 2.5, dueAt,
                dueAt.minus(Duration.ofDays(1)), Rating.GOOD, 1);
    }

    @Test
    void onlyCardsWhoseReviewDateIsReachedOrNewCardsAreDue() {
        Flashcard a1 = card("a", "1", 0);
        Flashcard a2 = card("a", "2", 1);
        Flashcard a3 = card("a", "3", 2);
        Flashcard b1 = card("b", "1", 0);
        List<ReviewState> states = List.of(
                state(a1, NOW.plus(Duration.ofHours(1))),   // pas encore due
                state(a2, NOW),                              // due maintenant
                state(b1, NOW.minus(Duration.ofDays(3))));  // en retard
        List<FlashcardDeck.DueCard> due = FlashcardDeck.due(List.of("a", "b"), List.of(a1, a2, a3, b1), states, NOW);
        // Révisées d'abord (échéance la plus ancienne), puis les nouvelles.
        assertThat(due).extracting(d -> d.card().id()).containsExactly("b:1", "a:2", "a:3");
        assertThat(due.get(2).state()).isNull();
    }

    @Test
    void cardsOfCoursesThatAreNotValidatedAreIgnoredAndNewCardsFollowTheRoadmapOrder() {
        List<Flashcard> cards = List.of(card("b", "2", 1), card("c", "1", 0), card("b", "1", 0), card("a", "1", 0));
        List<FlashcardDeck.DueCard> due = FlashcardDeck.due(List.of("b", "a"), cards, List.of(), NOW);
        assertThat(due).extracting(d -> d.card().id()).containsExactly("b:1", "b:2", "a:1");
    }

    @Test
    void cardsAreTheQuestionsOfTheExamWithTheirExpectedAnswer() {
        ExamDefinition exam = new ExamDefinition("python-basics", List.of(
                new ExamDefinition.Question("types", "What is the type of 3.0?",
                        List.of(new ExamDefinition.Option("a", "int"), new ExamDefinition.Option("b", "float")),
                        "b", "A decimal point makes a float."),
                ExamDefinition.Question.shortAnswer("len", "Which built-in gives the length of a list?",
                        List.of("len()", "len"), "len works on any sequence.")));
        List<Flashcard> cards = FlashcardSeeder.cardsOf(exam);
        assertThat(cards).containsExactly(
                new Flashcard("python-basics:types", "python-basics", "types", 0, "What is the type of 3.0?",
                        "float", "A decimal point makes a float."),
                new Flashcard("python-basics:len", "python-basics", "len", 1,
                        "Which built-in gives the length of a list?", "len()", "len works on any sequence."));
    }

    /** Dette « pas de plafond » : les révisions dues passent toutes, les nouvelles au-delà du reste attendent. */
    @Test
    void theDailyLimitHoldsBackNewCardsButNeverDueReviews() {
        Flashcard a1 = card("a", "1", 0);
        Flashcard a2 = card("a", "2", 1);
        Flashcard a3 = card("a", "3", 2);
        Flashcard b1 = card("b", "1", 0);
        Flashcard b2 = card("b", "2", 1);
        List<ReviewState> states = List.of(state(b2, NOW.minus(Duration.ofDays(1))));
        List<Flashcard> cards = List.of(a1, a2, a3, b1, b2);

        FlashcardDeck.Session two = FlashcardDeck.session(List.of("a", "b"), cards, states, NOW, 2);
        assertThat(two.cards()).extracting(d -> d.card().id()).containsExactly("b:2", "a:1", "a:2");
        assertThat(two.newLater()).isEqualTo(2);

        FlashcardDeck.Session none = FlashcardDeck.session(List.of("a", "b"), cards, states, NOW, -3);
        assertThat(none.cards()).extracting(d -> d.card().id()).containsExactly("b:2");
        assertThat(none.newLater()).isEqualTo(4);

        assertThat(FlashcardDeck.session(List.of("a", "b"), cards, states, NOW, 100).cards()).hasSize(5);
    }

    @Test
    void cardsIntroducedTodayAreCountedFromTheirFirstReview() {
        Flashcard a1 = card("a", "1", 0);
        Instant today = Instant.parse("2026-12-03T00:00:00Z");
        ReviewState old = state(a1, NOW);
        ReviewState introducedYesterday = new ReviewState("u|x", "u", "x", "a", 1, 1, 2.5, NOW, NOW, Rating.GOOD, 1,
                today.minusSeconds(1));
        ReviewState introducedToday = new ReviewState("u|y", "u", "y", "a", 1, 1, 2.5, NOW, NOW, Rating.GOOD, 1,
                today);
        assertThat(FlashcardRoadmapState.introducedSince(List.of(old, introducedYesterday, introducedToday), today))
                .isEqualTo(1);
    }

    @Test
    void authoredCardsHaveTheirOwnIdsAndInvalidFilesAreRejected() {
        AuthoredFlashcards.Deck deck = new AuthoredFlashcards.Deck("python-basics", List.of(
                new AuthoredFlashcards.Card("slicing", "Front?", "Back", null)));
        AuthoredFlashcards.validate(deck, "python-basics", true);
        assertThat(Flashcard.authoredIdOf("python-basics", "slicing")).isEqualTo("python-basics:card-slicing");

        org.assertj.core.api.ThrowableAssert.ThrowingCallable[] invalid = {
            () -> AuthoredFlashcards.validate(deck, "other", true),
            () -> AuthoredFlashcards.validate(deck, "python-basics", false),
            () -> AuthoredFlashcards.validate(new AuthoredFlashcards.Deck("python-basics", List.of()),
                    "python-basics", true),
            () -> AuthoredFlashcards.validate(new AuthoredFlashcards.Deck("python-basics", List.of(
                    new AuthoredFlashcards.Card("Bad Id", "F?", "B", null))), "python-basics", true),
            () -> AuthoredFlashcards.validate(new AuthoredFlashcards.Deck("python-basics", List.of(
                    new AuthoredFlashcards.Card("a", "F?", "B", null), new AuthoredFlashcards.Card("a", "G?", "B", null))),
                    "python-basics", true),
            () -> AuthoredFlashcards.validate(new AuthoredFlashcards.Deck("python-basics", List.of(
                    new AuthoredFlashcards.Card("a", "F?", " ", null))), "python-basics", true)
        };
        for (org.assertj.core.api.ThrowableAssert.ThrowingCallable call : invalid) {
            org.assertj.core.api.Assertions.assertThatThrownBy(call).isInstanceOf(IllegalArgumentException.class);
        }
    }

    /** Story #94 : les cartes notées AGAIN/HARD aujourd'hui reviennent en fin de séance, jusqu'à minuit. */
    @Test
    void cardsToRepeatTodayComeAfterTheOthersUntilTheEndOfTheDay() {
        Flashcard a1 = card("a", "1", 0);
        Flashcard a2 = card("a", "2", 1);
        Flashcard a3 = card("a", "3", 2);
        Flashcard a4 = card("a", "4", 3);
        Instant tomorrow = Instant.parse("2026-12-04T00:00:00Z");
        ReviewState again = new ReviewState(ReviewState.key("u", a1.id()), "u", a1.id(), "a", 0, 1, 1.96, tomorrow,
                NOW.minus(Duration.ofMinutes(5)), Rating.AGAIN, 1, NOW, tomorrow);
        ReviewState hard = new ReviewState(ReviewState.key("u", a2.id()), "u", a2.id(), "a", 1, 1, 2.36, tomorrow,
                NOW.minus(Duration.ofMinutes(10)), Rating.HARD, 1, NOW, tomorrow);
        ReviewState good = new ReviewState(ReviewState.key("u", a3.id()), "u", a3.id(), "a", 1, 1, 2.5, tomorrow,
                NOW, Rating.GOOD, 1, NOW, null);
        List<FlashcardDeck.DueCard> due = FlashcardDeck.due(List.of("a"), List.of(a1, a2, a3, a4),
                List.of(again, hard, good), NOW);
        // Nouvelle carte d'abord, puis les répétitions (la plus anciennement notée d'abord) ; GOOD n'est pas due.
        assertThat(due).extracting(d -> d.card().id()).containsExactly("a:4", "a:2", "a:1");
        assertThat(again.isRepeat(NOW)).isTrue();
        assertThat(good.isDue(NOW)).isFalse();
        // Après minuit, la répétition non faite cède la place à l'échéance SM-2 (le lendemain) : due normalement.
        assertThat(again.isRepeat(tomorrow)).isFalse();
        assertThat(again.isScheduledDue(tomorrow)).isTrue();
        // Le plafond de nouvelles cartes ne retient jamais une répétition.
        assertThat(FlashcardDeck.session(List.of("a"), List.of(a1, a2, a3, a4), List.of(again, hard, good), NOW, 0)
                .cards()).extracting(d -> d.card().id()).containsExactly("a:2", "a:1");
    }
}
