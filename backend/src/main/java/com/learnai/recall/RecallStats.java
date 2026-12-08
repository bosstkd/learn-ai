package com.learnai.recall;

import java.util.List;

/**
 * Statistiques des mini-quiz d'un cours pour l'apprenant (story #28) : par section, réponses données, réponses
 * justes, questions passées et nombre de quiz passés ; puis totaux. {@code accuracyPercent} = justes / réponses
 * (arrondi inférieur), null sans réponse.
 */
public record RecallStats(String courseId, List<SectionStats> sections, Totals totals) {

    public record SectionStats(int section, String sectionTitle, int answered, int correct, int skippedQuestions,
                               int skippedQuizzes, Integer accuracyPercent) {
    }

    public record Totals(int answered, int correct, int skippedQuestions, int skippedQuizzes, Integer accuracyPercent) {
    }

    static Integer accuracy(int answered, int correct) {
        return answered == 0 ? null : correct * 100 / answered;
    }
}
