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
}
