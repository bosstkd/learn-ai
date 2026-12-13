package com.learnai.quiz;

import com.learnai.exam.ExamDefinition.Question;
import com.learnai.roadmap.RoadmapResponse;
import com.learnai.roadmap.Status;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.random.RandomGenerator;

/**
 * Story #48 : règles PURES du quiz de rappel hebdomadaire : semaine (du lundi), modules éligibles (étapes VALIDÉES
 * ayant des cours), tirage de {@link #QUESTIONS} questions d'au moins {@link #MIN_MODULES} modules différents, score
 * par module et seuil de remise en révision ({@link #REVIEW_THRESHOLD_PERCENT}).
 */
public final class WeeklyQuizPlan {

    /** Questions par quiz hebdomadaire. */
    public static final int QUESTIONS = 5;
    /** Modules validés différents exigés (et représentés dans le quiz). */
    public static final int MIN_MODULES = 2;
    /** Un module dont le score est STRICTEMENT inférieur à ce seuil voit ses flashcards remises en révision. */
    public static final int REVIEW_THRESHOLD_PERCENT = 60;

    private WeeklyQuizPlan() {
    }

    /** Lundi de la semaine de {@code today}. */
    public static LocalDate weekStart(LocalDate today) {
        return today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }

    /** Modules validés (étapes VALIDATED avec au moins un cours), dans l'ordre du parcours. */
    public static List<RoadmapResponse.StepView> validatedModules(RoadmapResponse roadmap) {
        return roadmap.steps().stream().filter(s -> !s.courses().isEmpty() && s.status() == Status.VALIDATED)
                .toList();
    }

    /** Question tirée : module, cours, question. */
    public record Pick(String stepId, String courseId, Question question) {
    }

    /**
     * Tirage : modules mélangés pris À TOUR DE RÔLE (=> avec au moins 2 modules non vides, au moins 2 modules dans le
     * quiz), et dans chaque module ses cours à tour de rôle ; questions mélangées ; un identifiant de question déjà
     * tiré est sauté (localisation {@code question:<id>} sans ambiguïté).
     *
     * @param modules module -> (cours -> questions de sa banque)
     */
    public static List<Pick> draw(Map<String, Map<String, List<Question>>> modules, int count,
                                  RandomGenerator random) {
        List<String> order = new ArrayList<>(modules.keySet());
        shuffle(order, random);
        Map<String, Deque<String>> courseTurns = new LinkedHashMap<>();
        Map<String, Deque<Question>> queues = new LinkedHashMap<>();
        for (String step : order) {
            List<String> courses = new ArrayList<>(modules.get(step).keySet());
            shuffle(courses, random);
            courseTurns.put(step, new ArrayDeque<>(courses));
            for (String c : courses) {
                List<Question> qs = new ArrayList<>(modules.get(step).get(c));
                shuffle(qs, random);
                queues.put(step + "|" + c, new ArrayDeque<>(qs));
            }
        }
        List<Pick> picks = new ArrayList<>();
        Set<String> used = new HashSet<>();
        boolean progressed = true;
        while (picks.size() < count && progressed) {
            progressed = false;
            for (String step : order) {
                if (picks.size() >= count) {
                    break;
                }
                Pick pick = next(step, courseTurns.get(step), queues, used);
                if (pick != null) {
                    picks.add(pick);
                    progressed = true;
                }
            }
        }
        return picks;
    }

    private static Pick next(String step, Deque<String> courses, Map<String, Deque<Question>> queues,
                             Set<String> used) {
        for (int tries = courses.size(); tries > 0; tries--) {
            String course = courses.poll();
            courses.add(course);
            Deque<Question> queue = queues.get(step + "|" + course);
            while (!queue.isEmpty()) {
                Question q = queue.poll();
                if (used.add(q.id())) {
                    return new Pick(step, course, q);
                }
            }
        }
        return null;
    }

    /** Nombre de modules différents d'un tirage. */
    public static long moduleCount(List<WeeklyQuiz.Item> items) {
        return items.stream().map(WeeklyQuiz.Item::stepId).distinct().count();
    }

    /** Un score de {@code correct}/{@code total} est-il sous le seuil de remise en révision ? */
    public static boolean needsReview(int correct, int total) {
        return total > 0 && correct * 100L < (long) REVIEW_THRESHOLD_PERCENT * total;
    }

    /** Pourcentage arrondi à l'entier inférieur (0 sans question). */
    public static int percent(int correct, int total) {
        return total == 0 ? 0 : (int) (correct * 100L / total);
    }

    /**
     * Scores par module (ordre de première apparition dans le quiz) d'après les réponses données ; une question non
     * répondue ne compte pas. {@code requeuedCards} = 0 (posé après la remise en révision).
     */
    public static List<WeeklyQuiz.ModuleScore> scores(List<WeeklyQuiz.Item> items, List<WeeklyQuiz.Answer> answers) {
        Map<String, Boolean> byKey = new LinkedHashMap<>();
        for (WeeklyQuiz.Answer a : answers) {
            byKey.putIfAbsent(a.key(), a.correct());
        }
        Map<String, int[]> perModule = new LinkedHashMap<>();
        for (WeeklyQuiz.Item item : items) {
            Boolean correct = byKey.get(item.key());
            if (correct == null) {
                continue;
            }
            int[] score = perModule.computeIfAbsent(item.stepId(), k -> new int[2]);
            score[1]++;
            if (correct) {
                score[0]++;
            }
        }
        List<WeeklyQuiz.ModuleScore> out = new ArrayList<>();
        perModule.forEach((step, s) -> out.add(new WeeklyQuiz.ModuleScore(step, s[0], s[1], percent(s[0], s[1]),
                needsReview(s[0], s[1]), 0)));
        return out;
    }

    static <T> void shuffle(List<T> list, RandomGenerator random) {
        for (int i = list.size() - 1; i > 0; i--) {
            Collections.swap(list, i, random.nextInt(i + 1));
        }
    }
}
