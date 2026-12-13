package com.learnai.quiz;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.learnai.exam.ExamDefinition;
import com.learnai.exam.ExamDefinition.Question;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Story #140 : contrôle des réponses du quiz mixte (pur ; tirage : {@link ReviewQuizPlanTest}). */
class ReviewQuizServiceTest {

    private static Question q(String id) {
        return new Question(id, "Prompt " + id + "?", List.of(new ExamDefinition.Option("a", "Alpha"),
                new ExamDefinition.Option("b", "Beta")), "a", "Because.");
    }

    @Test
    void answersAreChecked() {
        Question choice = q("x");
        assertThat(ReviewQuizService.validAnswer(choice, "b")).isEqualTo("b");
        assertThatThrownBy(() -> ReviewQuizService.validAnswer(choice, "z"))
                .isInstanceOf(InvalidQuizAnswerException.class);
        assertThatThrownBy(() -> ReviewQuizService.validAnswer(choice, " "))
                .isInstanceOf(InvalidQuizAnswerException.class);
        assertThat(ReviewQuizService.parse("course:q1")).hasValueSatisfying(k -> assertThat(k)
                .containsExactly("course", "q1"));
        assertThat(ReviewQuizService.parse("nocolon")).isEmpty();
        assertThat(ReviewQuizService.parse(":q")).isEmpty();
    }
}
