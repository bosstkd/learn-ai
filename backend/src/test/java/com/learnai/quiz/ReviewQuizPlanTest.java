package com.learnai.quiz;

import static org.assertj.core.api.Assertions.assertThat;

import com.learnai.exam.ExamDefinition;
import com.learnai.exam.ExamDefinition.Question;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/** Story #65 : pondération par le score, entrelacement et bornes du tirage du quiz mixte (pur). */
class ReviewQuizPlanTest {

    private static Question q(String id) {
        return new Question(id, "Prompt " + id + "?", List.of(new ExamDefinition.Option("a", "Alpha"),
                new ExamDefinition.Option("b", "Beta")), "a", "Because.");
    }

    private static List<Question> bank(String prefix, int size) {
        List<Question> out = new ArrayList<>();
        for (int i = 1; i <= size; i++) {
            out.add(q(prefix + i));
        }
        return out;
    }

    private static Map<String, Long> perCourse(List<ReviewQuizPlan.Pick> picks) {
        return picks.stream().collect(Collectors.groupingBy(ReviewQuizPlan.Pick::courseId, Collectors.counting()));
    }

    @Test
    void theWeakerTheScoreTheHeavierTheCourse() {
        assertThat(ReviewQuizPlan.weight(100)).isEqualTo(ReviewQuizPlan.BASE_WEIGHT);
        assertThat(ReviewQuizPlan.weight(40)).isGreaterThan(ReviewQuizPlan.weight(80));
        assertThat(ReviewQuizPlan.weight(-5)).isEqualTo(ReviewQuizPlan.weight(0));
        assertThat(ReviewQuizPlan.weight(150)).isEqualTo(ReviewQuizPlan.weight(100));
    }

    @Test
    void questionsGoMostlyToTheCoursesWithTheLowestScoresButEveryCourseKeepsOne() {
        List<ReviewQuizPlan.Candidate> c = List.of(new ReviewQuizPlan.Candidate("strong", 100, 15),
                new ReviewQuizPlan.Candidate("weak", 40, 15));
        assertThat(ReviewQuizPlan.allocate(c, 10)).containsExactlyInAnyOrderEntriesOf(Map.of("strong", 1, "weak", 9));

        List<ReviewQuizPlan.Candidate> three = List.of(new ReviewQuizPlan.Candidate("a", 100, 15),
                new ReviewQuizPlan.Candidate("b", 80, 15), new ReviewQuizPlan.Candidate("c", 60, 15));
        Map<String, Integer> alloc = ReviewQuizPlan.allocate(three, 10);
        assertThat(alloc.values().stream().mapToInt(Integer::intValue).sum()).isEqualTo(10);
        assertThat(alloc.get("c")).isGreaterThan(alloc.get("b"));
        assertThat(alloc.get("b")).isGreaterThan(alloc.get("a"));
        assertThat(alloc.get("a")).isGreaterThanOrEqualTo(1);
    }

    @Test
    void equalScoresShareTheQuizEqually() {
        List<ReviewQuizPlan.Candidate> c = List.of(new ReviewQuizPlan.Candidate("a", 80, 15),
                new ReviewQuizPlan.Candidate("b", 80, 15));
        assertThat(ReviewQuizPlan.allocate(c, 10)).containsExactlyInAnyOrderEntriesOf(Map.of("a", 5, "b", 5));
    }

    @Test
    void theBankSizeCapsACourseAndTheRestGoesToTheOthers() {
        List<ReviewQuizPlan.Candidate> c = List.of(new ReviewQuizPlan.Candidate("weak", 0, 3),
                new ReviewQuizPlan.Candidate("strong", 100, 15));
        assertThat(ReviewQuizPlan.allocate(c, 10)).containsExactlyInAnyOrderEntriesOf(Map.of("weak", 3, "strong", 7));
        // moins de questions que de cours : les plus faibles d'abord
        List<ReviewQuizPlan.Candidate> many = List.of(new ReviewQuizPlan.Candidate("a", 90, 5),
                new ReviewQuizPlan.Candidate("b", 50, 5), new ReviewQuizPlan.Candidate("c", 70, 5));
        assertThat(ReviewQuizPlan.allocate(many, 2)).containsOnlyKeys("b", "c");
        // banque totale trop petite : tout est pris
        assertThat(ReviewQuizPlan.allocate(List.of(new ReviewQuizPlan.Candidate("a", 50, 2),
                new ReviewQuizPlan.Candidate("b", 50, 1)), 10)).containsExactlyInAnyOrderEntriesOf(Map.of("a", 2, "b", 1));
    }

    @Test
    void theDrawFollowsTheWeightingOverManySeedsAndIsInterleaved() {
        Map<String, List<Question>> banks = new LinkedHashMap<>();
        banks.put("weak", bank("w", 15));
        banks.put("mid", bank("m", 15));
        banks.put("strong", bank("s", 15));
        Map<String, Integer> scores = Map.of("weak", 40, "mid", 80, "strong", 100);
        for (int seed = 0; seed < 30; seed++) {
            List<ReviewQuizPlan.Pick> picks = ReviewQuizPlan.draw(banks, scores, 10, new Random(seed));
            assertThat(picks).hasSize(10);
            assertThat(picks).extracting(p -> p.question().id()).doesNotHaveDuplicates();
            Map<String, Long> n = perCourse(picks);
            assertThat(n.get("weak")).isGreaterThan(n.get("mid"));
            assertThat(n.get("mid")).isGreaterThanOrEqualTo(n.get("strong"));
            assertThat(n.get("strong")).isGreaterThanOrEqualTo(1);
            // entrelacé : jamais plus de questions consécutives du même cours que nécessaire
            int run = 1;
            int longest = 1;
            for (int i = 1; i < picks.size(); i++) {
                run = picks.get(i).courseId().equals(picks.get(i - 1).courseId()) ? run + 1 : 1;
                longest = Math.max(longest, run);
            }
            assertThat(longest).isLessThanOrEqualTo(3);
        }
    }

    @Test
    void equalCoursesAlternateStrictly() {
        Map<String, List<Question>> banks = new LinkedHashMap<>();
        banks.put("a", bank("a", 15));
        banks.put("b", bank("b", 15));
        for (int seed = 0; seed < 20; seed++) {
            List<String> courses = ReviewQuizPlan.draw(banks, Map.of("a", 80, "b", 80), 6, new Random(seed))
                    .stream().map(ReviewQuizPlan.Pick::courseId).toList();
            assertThat(courses).hasSize(6);
            for (int i = 1; i < courses.size(); i++) {
                assertThat(courses.get(i)).isNotEqualTo(courses.get(i - 1));
            }
        }
    }

    @Test
    void aQuestionIdAlreadyDrawnInAnotherCourseIsSkippedAndReplaced() {
        Map<String, List<Question>> banks = new LinkedHashMap<>();
        banks.put("a", List.of(q("why"), q("a2"), q("a3")));
        banks.put("b", List.of(q("why"), q("b2")));
        for (int seed = 0; seed < 20; seed++) {
            List<ReviewQuizPlan.Pick> picks = ReviewQuizPlan.draw(banks, Map.of("a", 80, "b", 80), 4,
                    new Random(seed));
            assertThat(picks).hasSize(4);
            assertThat(picks).extracting(p -> p.question().id()).doesNotHaveDuplicates();
        }
        assertThat(ReviewQuizPlan.draw(banks, Map.of(), 10, new Random(1))).hasSize(4);
    }

    @Test
    void storyOneSixtyThreeQuizAnswersAreCombinedWithTheExamScore() {
        // sans réponse au quiz : score d'examen, ou score par défaut
        assertThat(ReviewQuizPlan.weightingScore(60, 80, 0, 0)).isEqualTo(60);
        assertThat(ReviewQuizPlan.weightingScore(null, 80, 0, 0)).isEqualTo(80);
        // examen compté comme 5 réponses : (100 x 5 + 0) / 15 = 33
        assertThat(ReviewQuizPlan.weightingScore(100, 80, 0, 10)).isEqualTo(33);
        // (40 x 5 + 100 x 10) / 15 = 80
        assertThat(ReviewQuizPlan.weightingScore(40, 80, 10, 10)).isEqualTo(80);
        // (80 x 5 + 100 x 1) / 6 = 83,3
        assertThat(ReviewQuizPlan.weightingScore(null, 80, 1, 1)).isEqualTo(83);
        // bornes : plus de justes que de réponses, valeurs négatives, score hors 0..100
        assertThat(ReviewQuizPlan.weightingScore(150, 80, 20, 5)).isEqualTo(100);
        assertThat(ReviewQuizPlan.weightingScore(-10, 80, -3, 5)).isZero();
        // un cours bien réussi à l'examen mais raté au quiz pèse plus qu'un cours moyen à l'examen réussi au quiz
        assertThat(ReviewQuizPlan.weight(ReviewQuizPlan.weightingScore(100, 80, 0, 10)))
                .isGreaterThan(ReviewQuizPlan.weight(ReviewQuizPlan.weightingScore(60, 80, 10, 10)));
    }

    @Test
    void storyOneSixtyThreeTheMinimumIsTheOneSentByTheRoadmap() {
        assertThat(ReviewQuizPlan.MIN_VALIDATED_COURSES)
                .isEqualTo(com.learnai.roadmap.RoadmapResponse.REVIEW_QUIZ_MIN_COURSES).isEqualTo(2);
    }
}
