package com.learnai.quiz;

import static org.assertj.core.api.Assertions.assertThat;

import com.learnai.exam.ExamDefinition;
import com.learnai.exam.ExamDefinition.Question;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Story #48 : règles pures du quiz hebdomadaire. */
class WeeklyQuizPlanTest {

    private static List<Question> bank(String prefix, int n) {
        List<Question> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            out.add(new Question(prefix + i, "Prompt " + prefix + i + "?",
                    List.of(new ExamDefinition.Option("a", "A"), new ExamDefinition.Option("b", "B")), "a",
                    "Because."));
        }
        return out;
    }

    @Test
    void theWeekStartsOnMonday() {
        assertThat(WeeklyQuizPlan.weekStart(LocalDate.parse("2026-12-11"))).isEqualTo(LocalDate.parse("2026-12-07"));
        assertThat(WeeklyQuizPlan.weekStart(LocalDate.parse("2026-12-07"))).isEqualTo(LocalDate.parse("2026-12-07"));
        assertThat(WeeklyQuizPlan.weekStart(LocalDate.parse("2026-12-13"))).isEqualTo(LocalDate.parse("2026-12-07"));
    }

    @Test
    void fiveQuestionsAlwaysComeFromAtLeastTwoModulesWithoutRepeatingAQuestion() {
        for (int seed = 0; seed < 200; seed++) {
            Map<String, Map<String, List<Question>>> modules = new LinkedHashMap<>();
            modules.put("python", Map.of("py-1", bank("p", 15), "py-2", bank("q", 15)));
            modules.put("maths", Map.of("m-1", bank("m", 1)));
            List<WeeklyQuizPlan.Pick> picks = WeeklyQuizPlan.draw(modules, WeeklyQuizPlan.QUESTIONS,
                    new Random(seed));
            assertThat(picks).hasSize(5);
            Set<String> steps = new HashSet<>();
            Set<String> ids = new HashSet<>();
            picks.forEach(p -> {
                steps.add(p.stepId());
                ids.add(p.question().id());
            });
            assertThat(steps).containsExactlyInAnyOrder("python", "maths");
            assertThat(ids).hasSize(5);
        }
    }

    @Test
    void theCoursesOfAModuleTakeTurns() {
        Map<String, Map<String, List<Question>>> modules = new LinkedHashMap<>();
        Map<String, List<Question>> python = new LinkedHashMap<>();
        python.put("py-1", bank("p", 5));
        python.put("py-2", bank("q", 5));
        modules.put("python", python);
        modules.put("maths", Map.of("m-1", bank("m", 5)));
        List<WeeklyQuizPlan.Pick> picks = WeeklyQuizPlan.draw(modules, 5, new Random(1));
        Set<String> pythonCourses = new HashSet<>();
        picks.stream().filter(p -> p.stepId().equals("python")).forEach(p -> pythonCourses.add(p.courseId()));
        assertThat(pythonCourses).containsExactlyInAnyOrder("py-1", "py-2");
    }

    @Test
    void aModuleBelowSixtyPercentNeedsReview() {
        assertThat(WeeklyQuizPlan.needsReview(0, 2)).isTrue();
        assertThat(WeeklyQuizPlan.needsReview(1, 2)).isTrue();
        assertThat(WeeklyQuizPlan.needsReview(1, 3)).isTrue();
        assertThat(WeeklyQuizPlan.needsReview(2, 3)).isFalse();
        assertThat(WeeklyQuizPlan.needsReview(3, 5)).as("60 % pile : pas sous le seuil").isFalse();
        assertThat(WeeklyQuizPlan.needsReview(1, 1)).isFalse();
        assertThat(WeeklyQuizPlan.needsReview(0, 0)).isFalse();
    }

    @Test
    void scoresArePerModuleAndIgnoreUnansweredQuestions() {
        List<WeeklyQuiz.Item> items = List.of(
                new WeeklyQuiz.Item("c1:a", "python", "c1", "a", List.of()),
                new WeeklyQuiz.Item("m1:b", "maths", "m1", "b", List.of()),
                new WeeklyQuiz.Item("c1:c", "python", "c1", "c", List.of()),
                new WeeklyQuiz.Item("m1:d", "maths", "m1", "d", List.of()),
                new WeeklyQuiz.Item("c2:e", "python", "c2", "e", List.of()));
        List<WeeklyQuiz.Answer> answers = List.of(
                new WeeklyQuiz.Answer("c1:a", "x", true, null),
                new WeeklyQuiz.Answer("m1:b", "x", false, null),
                new WeeklyQuiz.Answer("c1:c", "x", true, null),
                new WeeklyQuiz.Answer("m1:d", "x", true, null));
        List<WeeklyQuiz.ModuleScore> scores = WeeklyQuizPlan.scores(items, answers);
        assertThat(scores).containsExactly(
                new WeeklyQuiz.ModuleScore("python", 2, 2, 100, false, 0),
                new WeeklyQuiz.ModuleScore("maths", 1, 2, 50, true, 0));
        assertThat(WeeklyQuizPlan.moduleCount(items)).isEqualTo(2);
    }

    @Test
    void storedOptionOrderIsKept() {
        Question q = bank("p", 1).get(0);
        assertThat(WeeklyQuizService.ordered(q, List.of("b", "a")).stream().map(ExamDefinition.Option::id))
                .containsExactly("b", "a");
        assertThat(WeeklyQuizService.ordered(q, List.of("b")).stream().map(ExamDefinition.Option::id))
                .containsExactly("b", "a");
    }
}
