package com.learnai.exam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.learnai.exam.ExamDefinition.Option;
import com.learnai.exam.ExamDefinition.Question;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ExamServiceTest {

    private static Question question(String id) {
        return new Question(id, "Prompt " + id, List.of(new Option("a", "A"), new Option("b", "B")), "a",
                "Because.");
    }

    private static final ExamDefinition EXAM = new ExamDefinition("c",
            List.of(question("q1"), question("q2"), question("q3"), question("q4")));

    @Test
    void threeCorrectAnswersOutOfFourPass() {
        ExamResult result = ExamService.grade(EXAM, Map.of("q1", "a", "q2", "a", "q3", "a", "q4", "b"));
        assertThat(result.correct()).isEqualTo(3);
        assertThat(result.scorePercent()).isEqualTo(75);
        assertThat(result.passed()).isTrue();
        assertThat(result.validation()).isNull();
        assertThat(result.corrections()).extracting(ExamResult.Correction::correct)
                .containsExactly(true, true, true, false);
        assertThat(result.corrections().get(3).correctOptionId()).isEqualTo("a");
        assertThat(result.corrections().get(3).explanation()).isEqualTo("Because.");
    }

    @Test
    void twoCorrectAnswersOutOfFourFail() {
        ExamResult result = ExamService.grade(EXAM, Map.of("q1", "a", "q2", "a", "q3", "b", "q4", "b"));
        assertThat(result.passed()).isFalse();
        assertThat(result.scorePercent()).isEqualTo(50);
    }

    @Test
    void missingUnknownOrInvalidAnswersAreRejected() {
        assertThatThrownBy(() -> ExamService.grade(EXAM, Map.of("q1", "a", "q2", "z", "q3", "a", "q9", "a")))
                .isInstanceOfSatisfying(InvalidExamAnswersException.class, e -> assertThat(e.getErrors())
                        .containsOnlyKeys("q2", "q4", "q9"));
        assertThatThrownBy(() -> ExamService.grade(EXAM, null)).isInstanceOf(InvalidExamAnswersException.class);
    }

    @Test
    void definitionsAreValidated() {
        assertThatThrownBy(() -> EXAM.validate("other")).hasMessageContaining("courseId");
        assertThatThrownBy(() -> new ExamDefinition("c", List.of(question("q1"), question("q1"), question("q2")))
                .validate("c")).hasMessageContaining("unique");
        Question wrong = new Question("q3", "P", List.of(new Option("a", "A"), new Option("b", "B")), "c", "E");
        assertThatThrownBy(() -> new ExamDefinition("c", List.of(question("q1"), question("q2"), wrong))
                .validate("c")).hasMessageContaining("correctOptionId");
        assertThatThrownBy(() -> new ExamDefinition("c", List.of(question("q1"))).validate("c"))
                .hasMessageContaining("questions");
    }

    @Test
    void theOrderChangesBetweenAttemptsButNeverTheContent() {
        java.util.Set<List<String>> orders = new java.util.HashSet<>();
        java.util.Set<List<String>> optionOrders = new java.util.HashSet<>();
        for (long seed = 0; seed < 30; seed++) {
            List<ExamResponse.QuestionView> views = ExamService.presentationOrder(EXAM.questions(),
                    java.util.Set.of(), new java.util.Random(seed));
            assertThat(views).extracting(ExamResponse.QuestionView::id)
                    .containsExactlyInAnyOrder("q1", "q2", "q3", "q4");
            views.forEach(v -> assertThat(v.options()).extracting(Option::id).containsExactlyInAnyOrder("a", "b"));
            orders.add(views.stream().map(ExamResponse.QuestionView::id).toList());
            optionOrders.add(views.get(0).options().stream().map(Option::id).toList());
        }
        assertThat(orders).hasSizeGreaterThan(5);
        assertThat(optionOrders).hasSize(2);
    }

    @Test
    void questionsMissedLastTimeArePresentedFirst() {
        for (long seed = 0; seed < 10; seed++) {
            List<String> ids = ExamService.presentationOrder(EXAM.questions(), java.util.Set.of("q2", "q4"),
                    new java.util.Random(seed)).stream().map(ExamResponse.QuestionView::id).toList();
            assertThat(ids.subList(0, 2)).containsExactlyInAnyOrder("q2", "q4");
        }
    }

    @Test
    void theMissedQuestionsOfTheLastAttemptAreRemembered() {
        java.time.Instant t = java.time.Instant.parse("2026-01-01T00:00:00Z");
        List<ExamAttempt> attempts = List.of(
                new ExamAttempt(null, "u", "c", t.plusSeconds(60), 3, 4, 75, true, List.of("q3")),
                new ExamAttempt(null, "u", "c", t, 1, 4, 25, false, List.of("q1", "q2", "q3")));
        assertThat(ExamHistory.missedLastTime(attempts)).containsExactly("q3");
        assertThat(ExamHistory.missedLastTime(List.of())).isEmpty();
    }

    // --- Banque de questions (story #88) ---

    private static final List<Question> BANK = java.util.stream.IntStream.rangeClosed(1, 8)
            .mapToObj(i -> question("q" + i)).toList();

    private static final java.time.Instant T0 = java.time.Instant.parse("2026-01-01T00:00:00Z");

    private static ExamAttempt asked(int minutes, List<String> questionIds, List<String> missed) {
        return new ExamAttempt(null, "u", "c", T0.plusSeconds(60L * minutes), 4 - missed.size(), 4,
                (4 - missed.size()) * 25, missed.size() <= 1, missed, questionIds);
    }

    private static List<String> ids(List<Question> questions) {
        return questions.stream().map(Question::id).toList();
    }

    @Test
    void aFirstDrawTakesFourDistinctQuestionsAtRandom() {
        java.util.Set<java.util.Set<String>> draws = new java.util.HashSet<>();
        for (long seed = 0; seed < 30; seed++) {
            List<String> drawn = ids(ExamService.draw(BANK, List.of(), 4, new java.util.Random(seed)));
            assertThat(drawn).hasSize(4).doesNotHaveDuplicates();
            draws.add(java.util.Set.copyOf(drawn));
        }
        assertThat(draws).hasSizeGreaterThan(10);
        assertThat(ExamService.draw(BANK.subList(0, 3), List.of(), 4, new java.util.Random(1))).hasSize(3);
    }

    @Test
    void missedQuestionsComeFirstThenNeverAskedThenTheLeastRecentlyAsked() {
        List<ExamAttempt> history = List.of(
                asked(0, List.of("q1", "q2", "q3", "q4"), List.of()),
                asked(10, List.of("q5", "q6", "q7", "q8"), List.of("q6")));
        for (long seed = 0; seed < 20; seed++) {
            List<String> drawn = ids(ExamService.draw(BANK, history, 4, new java.util.Random(seed)));
            assertThat(drawn.get(0)).isEqualTo("q6");
            assertThat(drawn.subList(1, 4)).isSubsetOf("q1", "q2", "q3", "q4"); // les moins récentes
        }
        List<ExamAttempt> partial = List.of(asked(0, List.of("q1", "q2", "q3", "q4"), List.of()));
        assertThat(ids(ExamService.draw(BANK, partial, 4, new java.util.Random(3))))
                .containsExactlyInAnyOrder("q5", "q6", "q7", "q8"); // jamais posées
    }

    @Test
    void legacyAttemptsWithoutAskedQuestionsOnlyCountTheirMissedQuestions() {
        ExamAttempt legacy = new ExamAttempt(null, "u", "c", T0, 3, 4, 75, true, List.of("q2"));
        assertThat(legacy.questionIds()).isNull();
        List<String> drawn = ids(ExamService.draw(BANK, List.of(legacy), 4, new java.util.Random(5)));
        assertThat(drawn.get(0)).isEqualTo("q2");
        assertThat(drawn).hasSize(4).doesNotHaveDuplicates();
    }

    @Test
    void onlyTheDrawnQuestionsAreGraded() {
        ExamDefinition bank = new ExamDefinition("c", BANK);
        ExamResult result = ExamService.grade(bank, List.of("q2", "q5", "q7", "q8"),
                Map.of("q2", "a", "q5", "a", "q7", "a", "q8", "b"));
        assertThat(result.total()).isEqualTo(4);
        assertThat(result.correct()).isEqualTo(3);
        assertThat(result.corrections()).extracting(ExamResult.Correction::questionId)
                .containsExactly("q2", "q5", "q7", "q8");
        assertThatThrownBy(() -> ExamService.grade(bank, List.of("q2", "q5", "q7", "q8"),
                Map.of("q2", "a", "q5", "a", "q7", "a", "q1", "a")))
                .as("a bank question that was not drawn").isInstanceOf(StaleExamException.class);
        assertThatThrownBy(() -> ExamService.grade(bank, List.of("q2", "gone"), Map.of("q2", "a")))
                .as("a drawn question removed from the bank").isInstanceOf(StaleExamException.class);
        assertThatThrownBy(() -> ExamService.grade(bank, List.of("q2", "q5"), Map.of("q2", "a")))
                .isInstanceOfSatisfying(InvalidExamAnswersException.class,
                        e -> assertThat(e.getErrors()).containsOnlyKeys("q5"));
    }

    @Test
    void anAttemptLastsAsLongAsTheQuestionsAsked() {
        assertThat(new ExamDefinition("c", BANK).questionsPerAttempt()).isEqualTo(4);
        assertThat(new ExamDefinition("c", BANK).estimatedMinutes()).isEqualTo(4);
        assertThat(new ExamDefinition("c", BANK.subList(0, 3)).estimatedMinutes()).isEqualTo(3);
    }
}
