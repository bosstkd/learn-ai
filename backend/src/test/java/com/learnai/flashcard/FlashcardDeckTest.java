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
}
