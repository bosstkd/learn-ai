package com.learnai.quiz;

import java.util.List;

/**
 * Story #48 : bilan du quiz hebdomadaire terminé : score global et score PAR MODULE ; un module sous
 * {@code reviewThresholdPercent} a vu ses flashcards remises en révision ({@code requeuedCards} états SM-2 redevenus
 * dus aujourd'hui).
 */
public record WeeklyQuizSummary(int correct, int total, int scorePercent, int reviewThresholdPercent,
                                List<Module> modules) {

    public record Module(String stepId, String stepTitle, int correct, int total, int percent, boolean needsReview,
                         int requeuedCards) {
    }
}
