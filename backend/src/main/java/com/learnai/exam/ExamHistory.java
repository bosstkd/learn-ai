package com.learnai.exam;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Historique et statistiques des tentatives d'un apprenant sur l'examen d'un cours, avec la prochaine révision
 * (répétition espacée, boîtes de Leitner) ; calcul pur ({@link #of}).
 * <ul>
 *   <li>Chaque réussite faite à l'échéance (ou la première) fait monter d'une boîte : la révision suivante est
 *   prévue {@link #REVIEW_INTERVALS} plus tard (1, 3, 7, 14, 30, 60 puis 120 jours). Une réussite avant
 *   l'échéance (examen repassé tout de suite) ne change rien.</li>
 *   <li>Un échec après une réussite ramène à la première boîte : révision le lendemain.</li>
 *   <li>Jamais réussi : pas de révision ({@code nextReviewAt} {@code null}).</li>
 * </ul>
 * {@code recent} : les {@link #RECENT_ATTEMPTS} dernières tentatives, de la plus récente à la plus ancienne.
 */
public record ExamHistory(int attempts, int passedAttempts, Integer bestScorePercent, Integer lastScorePercent,
                          Integer averageScorePercent, Instant lastAttemptAt, int reviewLevel, Instant nextReviewAt,
                          boolean reviewDue, List<AttemptView> recent) {

    static final List<Duration> REVIEW_INTERVALS = List.of(Duration.ofDays(1), Duration.ofDays(3),
            Duration.ofDays(7), Duration.ofDays(14), Duration.ofDays(30), Duration.ofDays(60), Duration.ofDays(120));

    static final int RECENT_ATTEMPTS = 10;

    /** Résumé d'une tentative. */
    public record AttemptView(Instant attemptedAt, int correct, int total, int scorePercent, boolean passed) {
    }

    /** Historique vide (aucune tentative). */
    public static ExamHistory empty() {
        return of(List.of(), Instant.EPOCH);
    }

    /** @param attempts tentatives d'un apprenant sur un cours, dans n'importe quel ordre */
    public static ExamHistory of(List<ExamAttempt> attempts, Instant now) {
        List<ExamAttempt> chronological = attempts.stream()
                .sorted(Comparator.comparing(ExamAttempt::attemptedAt)).toList();
        int level = 0;
        Instant due = null;
        int passed = 0;
        int best = -1;
        long sum = 0;
        for (ExamAttempt a : chronological) {
            sum += a.scorePercent();
            best = Math.max(best, a.scorePercent());
            if (a.passed()) {
                passed++;
                if (due == null || level == 0 || !a.attemptedAt().isBefore(due)) {
                    level = Math.min(level + 1, REVIEW_INTERVALS.size());
                    due = a.attemptedAt().plus(REVIEW_INTERVALS.get(level - 1));
                }
            } else if (due != null) {
                level = 0;
                due = a.attemptedAt().plus(REVIEW_INTERVALS.get(0));
            }
        }
        int count = chronological.size();
        ExamAttempt last = count == 0 ? null : chronological.get(count - 1);
        List<AttemptView> recent = new ArrayList<>();
        for (int i = count - 1; i >= 0 && recent.size() < RECENT_ATTEMPTS; i--) {
            ExamAttempt a = chronological.get(i);
            recent.add(new AttemptView(a.attemptedAt(), a.correct(), a.total(), a.scorePercent(), a.passed()));
        }
        return new ExamHistory(count, passed, count == 0 ? null : best,
                last == null ? null : last.scorePercent(), count == 0 ? null : (int) (sum / count),
                last == null ? null : last.attemptedAt(), level, due, due != null && !now.isBefore(due),
                List.copyOf(recent));
    }

    /** Questions ratées à la dernière tentative (vide s'il n'y en a pas). */
    static List<String> missedLastTime(List<ExamAttempt> attempts) {
        return attempts.stream().max(Comparator.comparing(ExamAttempt::attemptedAt))
                .map(a -> a.missedQuestionIds() == null ? List.<String>of() : a.missedQuestionIds())
                .orElse(List.of());
    }
}
