package com.learnai.roadmap;

import java.time.Instant;
import java.util.List;

/**
 * Révisions espacées dues par un apprenant (examens de cours à repasser), telles que la roadmap les affiche.
 * Interface définie dans {@code roadmap} et implémentée dans {@code exam} ({@code exam.ExamReviews}) : le package
 * {@code roadmap} ne dépend pas de {@code exam} (vérifié par {@code PackageDependenciesTest}).
 */
public interface LearnerReviews {

    /** Cours dont la révision est due maintenant, toutes roadmaps confondues : une requête. */
    List<Review> dueReviews(String userId);

    /** {@code dueAt} : date prévue de la révision ; {@code lastScorePercent} : score de la dernière tentative. */
    record Review(String courseId, Instant dueAt, int lastScorePercent) {
    }
}
