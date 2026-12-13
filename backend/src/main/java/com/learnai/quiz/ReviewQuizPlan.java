package com.learnai.quiz;

import com.learnai.exam.ExamDefinition.Question;
import com.learnai.roadmap.RoadmapResponse;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.random.RandomGenerator;

/**
 * Story #65 : règles PURES du quiz de révision mixte.
 * <ul>
 *   <li>ouvert à partir de {@link #MIN_VALIDATED_COURSES} cours validés (avec examen) ;</li>
 *   <li>SÉLECTION PONDÉRÉE : poids d'un cours = {@link #BASE_WEIGHT} + (100 - score) ({@link #weight}), score =
 *   {@link #weightingScore} : moyenne des tentatives d'examen du cours (sans tentative, validé par le positionnement :
 *   {@code defaultScore}) combinée aux dernières réponses au quiz mixte (story #163) ;</li>
 *   <li>RÉPARTITION ({@link #allocate}) : chaque cours a au moins une question si le nombre le permet (entrelacement),
 *   le reste par la méthode de Sainte-Laguë (plus forte moyenne {@code poids / (2 x attribuées + 1)}), dans la limite
 *   de la banque ; égalité : score le plus faible, puis identifiant ;</li>
 *   <li>ORDRE ({@link #draw}) : les questions de chaque cours sont réparties régulièrement sur le quiz (clé
 *   {@code (i + 0.5) / n}), à clé égale dans un ordre de cours tiré une fois => cours à parts égales alternés ;</li>
 *   <li>thème à retravailler = cours dont le taux de réussite dans le quiz est STRICTEMENT inférieur à
 *   {@link #REVIEW_THRESHOLD_PERCENT} (calculé par l'écran : le quiz ne stocke rien).</li>
 * </ul>
 */
public final class ReviewQuizPlan {

    /** Story #163 : valeur UNIQUE, exposée à l'écran par la roadmap ({@code reviewQuizMinCourses}). */
    public static final int MIN_VALIDATED_COURSES = RoadmapResponse.REVIEW_QUIZ_MIN_COURSES;
    public static final int BASE_WEIGHT = 10;
    public static final int REVIEW_THRESHOLD_PERCENT = 60;
    /**
     * Story #163 : poids du score d'examen dans {@link #weightingScore}, exprimé en nombre de réponses au quiz : avec
     * 10 réponses récentes, le quiz compte pour 2/3 et l'examen pour 1/3.
     */
    public static final int EXAM_WEIGHT_IN_ANSWERS = 5;

    private ReviewQuizPlan() {
    }

    /** Cours candidat : score (0..100) et nombre de questions de sa banque. */
    public record Candidate(String courseId, int scorePercent, int available) {
    }

    /** Question tirée : cours + question. */
    public record Pick(String courseId, Question question) {
    }

    /** Poids d'un cours : plus le score est faible, plus il pèse ; jamais nul. */
    public static int weight(int scorePercent) {
        return BASE_WEIGHT + (100 - Math.max(0, Math.min(100, scorePercent)));
    }

    /**
     * Story #163 : score retenu pour la pondération = moyenne PONDÉRÉE du score d'examen ({@code examScore}, compté
     * comme {@link #EXAM_WEIGHT_IN_ANSWERS} réponses ; null = {@code defaultScore}) et des réponses récentes au quiz
     * mixte ({@code quizCorrect} justes sur {@code quizAnswered}), arrondie, bornée à 0..100. Sans réponse au quiz =
     * score d'examen.
     */
    public static int weightingScore(Integer examScore, int defaultScore, int quizCorrect, int quizAnswered) {
        int exam = Math.max(0, Math.min(100, examScore == null ? defaultScore : examScore));
        int answered = Math.max(0, quizAnswered);
        if (answered == 0) {
            return exam;
        }
        int correct = Math.max(0, Math.min(answered, quizCorrect));
        long numerator = (long) exam * EXAM_WEIGHT_IN_ANSWERS + 100L * correct;
        long denominator = EXAM_WEIGHT_IN_ANSWERS + answered;
        return (int) Math.round((double) numerator / denominator);
    }

    /** Nombre de questions par cours (ordre des candidats conservé ; cours à 0 absents). */
    public static Map<String, Integer> allocate(List<Candidate> candidates, int count) {
        List<Candidate> usable = candidates.stream().filter(c -> c.available() > 0).toList();
        int capacity = usable.stream().mapToInt(Candidate::available).sum();
        int total = Math.max(0, Math.min(count, capacity));
        Map<String, Integer> alloc = new LinkedHashMap<>();
        usable.forEach(c -> alloc.put(c.courseId(), 0));
        int given = 0;
        if (total >= usable.size()) {
            for (Candidate c : usable) {
                alloc.put(c.courseId(), 1);
                given++;
            }
        }
        // plus forte moyenne d'abord, comparée EXACTEMENT (produits en croisé, pas de flottants)
        Comparator<Candidate> byQuotient = (a, b) -> Long.compare(
                (long) weight(b.scorePercent()) * (2L * alloc.get(a.courseId()) + 1),
                (long) weight(a.scorePercent()) * (2L * alloc.get(b.courseId()) + 1));
        Comparator<Candidate> priority = byQuotient
                .thenComparingInt(Candidate::scorePercent)
                .thenComparing(Candidate::courseId);
        while (given < total) {
            Candidate next = usable.stream().filter(c -> alloc.get(c.courseId()) < c.available())
                    .min(priority).orElseThrow();
            alloc.merge(next.courseId(), 1, Integer::sum);
            given++;
        }
        alloc.values().removeIf(n -> n == 0);
        return alloc;
    }

    /**
     * Tirage : répartition {@link #allocate}, questions au hasard dans chaque banque (un identifiant de question déjà
     * tiré dans un autre cours est sauté : la localisation {@code question:<id>.*} reste sans ambiguïté ; le manque
     * est comblé par les cours les plus faibles qui ont encore des questions), puis ordre entrelacé.
     */
    public static List<Pick> draw(Map<String, List<Question>> banks, Map<String, Integer> scores, int count,
                                  RandomGenerator random) {
        List<Candidate> candidates = new ArrayList<>();
        Map<String, Deque<Question>> queues = new LinkedHashMap<>();
        for (Map.Entry<String, List<Question>> e : banks.entrySet()) {
            List<Question> qs = new ArrayList<>(e.getValue());
            shuffle(qs, random);
            queues.put(e.getKey(), new ArrayDeque<>(qs));
            candidates.add(new Candidate(e.getKey(), scores.getOrDefault(e.getKey(), 100), qs.size()));
        }
        Map<String, Integer> alloc = allocate(candidates, count);
        Set<String> used = new HashSet<>();
        Map<String, List<Question>> taken = new LinkedHashMap<>();
        int picked = 0;
        for (Map.Entry<String, Integer> a : alloc.entrySet()) {
            List<Question> mine = new ArrayList<>();
            Deque<Question> queue = queues.get(a.getKey());
            while (mine.size() < a.getValue() && !queue.isEmpty()) {
                Question q = queue.poll();
                if (used.add(q.id())) {
                    mine.add(q);
                }
            }
            taken.put(a.getKey(), mine);
            picked += mine.size();
        }
        int wanted = alloc.values().stream().mapToInt(Integer::intValue).sum();
        List<Candidate> byWeakness = new ArrayList<>(candidates);
        byWeakness.sort(Comparator.comparingInt(Candidate::scorePercent).thenComparing(Candidate::courseId));
        for (Candidate c : byWeakness) {
            Deque<Question> queue = queues.get(c.courseId());
            while (picked < wanted && !queue.isEmpty()) {
                Question q = queue.poll();
                if (used.add(q.id())) {
                    taken.computeIfAbsent(c.courseId(), k -> new ArrayList<>()).add(q);
                    picked++;
                }
            }
        }
        return interleave(taken, random);
    }

    /** Ordre entrelacé : questions de chaque cours réparties régulièrement ; à égalité, ordre de cours tiré. */
    static List<Pick> interleave(Map<String, List<Question>> taken, RandomGenerator random) {
        List<String> courses = new ArrayList<>(taken.keySet());
        shuffle(courses, random);
        Map<String, Integer> rank = new HashMap<>();
        for (int i = 0; i < courses.size(); i++) {
            rank.put(courses.get(i), i);
        }
        record Keyed(double key, int rank, Pick pick) {
        }
        List<Keyed> keyed = new ArrayList<>();
        for (Map.Entry<String, List<Question>> e : taken.entrySet()) {
            int n = e.getValue().size();
            for (int i = 0; i < n; i++) {
                keyed.add(new Keyed((i + 0.5) / n, rank.get(e.getKey()), new Pick(e.getKey(), e.getValue().get(i))));
            }
        }
        keyed.sort(Comparator.comparingDouble(Keyed::key).thenComparingInt(Keyed::rank));
        return keyed.stream().map(Keyed::pick).toList();
    }

    static <T> void shuffle(List<T> list, RandomGenerator random) {
        for (int i = list.size() - 1; i > 0; i--) {
            Collections.swap(list, i, random.nextInt(i + 1));
        }
    }
}
