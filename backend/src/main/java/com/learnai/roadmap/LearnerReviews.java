package com.learnai.roadmap;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

/**
 * Révisions espacées dues par un apprenant (examens de cours à repasser), telles que la roadmap les affiche.
 * Interface définie dans {@code roadmap} et implémentée dans {@code exam} ({@code exam.ExamReviews}) : le package
 * {@code roadmap} ne dépend pas de {@code exam} (vérifié par {@code PackageDependenciesTest}).
 */
public interface LearnerReviews {

    /**
     * Cours parmi {@code courseIds} dont la révision est due maintenant : une requête filtrée côté serveur (au plus
     * un résultat par cours demandé), aucune si {@code courseIds} est vide.
     */
    List<Review> dueReviews(String userId, Collection<String> courseIds);

    /** {@code dueAt} : date prévue de la révision ; {@code lastScorePercent} : score de la dernière tentative. */
    record Review(String courseId, Instant dueAt, int lastScorePercent) {
    }
}
