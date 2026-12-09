package com.learnai.quiz;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.learnai.exam.ExamDefinition;
import com.learnai.exam.ExamDefinition.Question;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;

/** Story #140 : tirage alterné et contrôle des réponses du quiz mixte (pur). */
class ReviewQuizServiceTest {

    private static Question q(String id) {
        return new Question(id, "Prompt " + id + "?", List.of(new ExamDefinition.Option("a", "Alpha"),
                new ExamDefinition.Option("b", "Beta")), "a", "Because.");
    }

    private static List<Question> bank(String... ids) {
        List<Question> out = new ArrayList<>();
        for (String id : ids) {
            out.add(q(id));
        }
        return out;
    }

    @Test
    void questionsAlternateBetweenCoursesUntilOnlyOneCourseIsLeft() {
        Map<String, List<Question>> banks = new LinkedHashMap<>();
        banks.put("a", bank("a1", "a2", "a3", "a4", "a5"));
        banks.put("b", bank("b1", "b2"));
        banks.put("c", bank("c1", "c2"));
        for (int seed = 0; seed < 20; seed++) {
            List<ReviewQuizService.Pick> picks = ReviewQuizService.draw(banks, 8, new Random(seed));
            List<String> courses = picks.stream().map(ReviewQuizService.Pick::courseId).toList();
            assertThat(courses).hasSize(8);
            // les 6 premières : 2 tours complets, chaque cours une fois par tour
            assertThat(courses.subList(0, 3)).containsExactlyInAnyOrder("a", "b", "c");
            assertThat(courses.subList(3, 6)).containsExactlyInAnyOrder("a", "b", "c");
            assertThat(courses.subList(6, 8)).containsOnly("a");
        }
    }

    @Test
    void aQuestionIdAlreadyDrawnInAnotherCourseIsSkippedAndTheCountIsBounded() {
        Map<String, List<Question>> banks = new LinkedHashMap<>();
        banks.put("a", bank("why", "a2"));
        banks.put("b", bank("why"));
        List<ReviewQuizService.Pick> picks = ReviewQuizService.draw(banks, 10, new Random(1));
        assertThat(picks).extracting(p -> p.question().id()).containsExactlyInAnyOrder("why", "a2");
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
