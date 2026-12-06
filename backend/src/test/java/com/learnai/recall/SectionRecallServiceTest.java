package com.learnai.recall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.learnai.exam.RecallBank;
import com.learnai.exam.ExamDefinition.Option;
import com.learnai.exam.ExamDefinition.Question;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.random.RandomGenerator;
import org.junit.jupiter.api.Test;

class SectionRecallServiceTest {

    private static final List<Option> OPTIONS = List.of(new Option("a", "Alpha"), new Option("b", "Beta"));

    private static Question choice(String id, int section) {
        return new Question(id, "Prompt " + id + "?", OPTIONS, "b", "Because.").withSection(section);
    }

    private static SectionRecallAnswer answered(String qid, boolean correct, int minute) {
        return new SectionRecallAnswer(null, "u", "c", 1, qid, "a", correct, Instant.parse("2026-12-01T10:00:00Z").plusSeconds(60L * minute));
    }

    @Test
    void keepsOnlyTheQuestionsOfTheSectionInBankOrder() {
        RecallBank bank = new RecallBank(Map.of("c", List.of(choice("q1", 2), choice("q2", 1),
                Question.shortAnswer("q3", "Name?", List.of("x"), "Because.").withSection(2), choice("q4", 1))));
        assertThat(bank.questionsOfSection("c", 1)).extracting(Question::id).containsExactly("q2", "q4");
        assertThat(bank.questionsOfSection("c", 3)).isEmpty();
        assertThat(bank.questionsOfSection("other", 1)).isEmpty();
    }

    /** Story #110 : options mélangées à chaque présentation, comme à l'examen ; contenu inchangé. */
    @Test
    void optionsAreShuffledLikeInTheExam() {
        List<Option> four = List.of(new Option("a", "A"), new Option("b", "B"), new Option("c", "C"), new Option("d", "D"));
        RandomGenerator random = new SplittableRandom(7);
        Set<List<String>> orders = new HashSet<>();
        for (int i = 0; i < 50; i++) {
            List<Option> shuffled = SectionRecallService.shuffled(four, random);
            assertThat(shuffled).containsExactlyInAnyOrderElementsOf(four);
            orders.add(shuffled.stream().map(Option::id).toList());
        }
        assertThat(orders).as("several orders, not always the bank order").hasSizeGreaterThan(5);
        assertThat(SectionRecallService.shuffled(four, new SplittableRandom(7)))
                .isEqualTo(SectionRecallService.shuffled(four, new SplittableRandom(7)));
        assertThat(four).extracting(Option::id).containsExactly("a", "b", "c", "d"); // source intacte
    }

    @Test
    void choosesNeverAskedThenMissedThenLeastRecentlyAsked() {
        List<Question> qs = List.of(choice("q1", 1), choice("q2", 1), choice("q3", 1));
        assertThat(SectionRecallService.choose(qs, List.of()).orElseThrow().id()).isEqualTo("q1");
        assertThat(SectionRecallService.choose(qs, List.of(answered("q1", true, 0))).orElseThrow().id()).isEqualTo("q2");
        List<SectionRecallAnswer> all = List.of(answered("q1", true, 0), answered("q2", true, 1), answered("q3", false, 2));
        assertThat(SectionRecallService.choose(qs, all).orElseThrow().id()).isEqualTo("q3");
        List<SectionRecallAnswer> allRight = List.of(answered("q1", true, 5), answered("q2", true, 1),
                answered("q3", true, 2), answered("q2", false, 0));
        assertThat(SectionRecallService.choose(qs, allRight).orElseThrow().id()).isEqualTo("q2");
        assertThat(SectionRecallService.choose(List.of(), List.of())).isEmpty();
    }

    /** Story #28 : quiz = les premières questions dans l'ordre de choose, au plus max. */
    @Test
    void theQuizTakesUpToThreeQuestionsInChoiceOrder() {
        List<Question> qs = List.of(choice("q1", 1), choice("q2", 1), choice("q3", 1), choice("q4", 1));
        assertThat(SectionRecallService.quiz(qs, List.of(), SectionRecallService.QUIZ_MAX_QUESTIONS))
                .extracting(Question::id).containsExactly("q1", "q2", "q3");
        assertThat(SectionRecallService.quiz(qs, List.of(answered("q1", false, 0), answered("q2", true, 1)), 3))
                .extracting(Question::id).containsExactly("q3", "q4", "q1");
        assertThat(SectionRecallService.quiz(qs.subList(0, 2), List.of(), 3)).hasSize(2);
        assertThat(SectionRecallService.quiz(List.of(), List.of(), 3)).isEmpty();
    }

    @Test
    void statsCountAnswersAndSkipsPerExistingSection() {
        Map<Integer, String> titles = new java.util.LinkedHashMap<>();
        titles.put(2, "Two");
        titles.put(1, "One");
        Instant at = Instant.parse("2026-12-01T10:00:00Z");
        List<SectionRecallAnswer> answers = List.of(answered("q1", true, 0), answered("q2", false, 1),
                answered("q3", true, 2), new SectionRecallAnswer(null, "u", "c", 9, "gone", "a", true, at));
        List<SectionRecallSkip> skipped = List.of(new SectionRecallSkip(null, "u", "c", 2, List.of("x", "y"), at),
                new SectionRecallSkip(null, "u", "c", 7, List.of("z"), at));
        RecallStats stats = SectionRecallService.stats("c", titles, answers, skipped);
        assertThat(stats.sections()).extracting(RecallStats.SectionStats::section).containsExactly(1, 2);
        assertThat(stats.sections().get(0)).isEqualTo(new RecallStats.SectionStats(1, "One", 3, 2, 0, 0, 66));
        assertThat(stats.sections().get(1)).isEqualTo(new RecallStats.SectionStats(2, "Two", 0, 0, 2, 1, null));
        assertThat(stats.totals()).isEqualTo(new RecallStats.Totals(3, 2, 2, 1, 66));
    }

    @Test
    void validatesAndLabelsAnswers() {
        Question q = choice("q1", 1);
        assertThat(SectionRecallService.expectedLabel(q)).isEqualTo("Beta");
        assertThat(SectionRecallService.validAnswer(q, "a")).isEqualTo("a");
        assertThatThrownBy(() -> SectionRecallService.validAnswer(q, "c")).isInstanceOf(InvalidRecallAnswerException.class);
        assertThatThrownBy(() -> SectionRecallService.validAnswer(q, " ")).isInstanceOf(InvalidRecallAnswerException.class);
        Question tf = Question.trueFalse("t", "Sky is blue.", true, "Yes.");
        assertThat(SectionRecallService.expectedLabel(tf)).isEqualTo("True");
        Question sa = Question.shortAnswer("s", "Name?", List.of("docstring", "doc string"), "Yes.");
        assertThat(SectionRecallService.validAnswer(sa, "  Docstring ")).isEqualTo("Docstring");
        assertThat(SectionRecallService.expectedLabel(sa)).isEqualTo("docstring");
    }
}
