package com.learnai.quiz;

/**
 * Story #48 : état du quiz hebdomadaire affiché par le tableau de bord (sans tirage ni écriture) :
 * {@code LOCKED} (moins de {@code minModules} modules validés), {@code AVAILABLE} (pas encore ouvert cette semaine),
 * {@code IN_PROGRESS} ({@code answered}/{@code total}), {@code COMPLETED} ({@code scorePercent},
 * {@code modulesToReview} modules remis en révision). Le quiz suivant est proposé à partir de {@code nextWeekStart}.
 */
public record WeeklyQuizStatus(State state, String weekStart, String nextWeekStart, int validatedModules,
                               int minModules, int answered, int total, Integer scorePercent, int modulesToReview) {

    public enum State {
        LOCKED,
        AVAILABLE,
        IN_PROGRESS,
        COMPLETED
    }
}
