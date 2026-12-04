package com.learnai.roadmap;

import java.time.Instant;
import java.util.Optional;
import java.util.Set;

/**
 * État de positionnement d'un apprenant, par roadmap, tel que la roadmap en a besoin. Interface définie dans {@code roadmap}
 * et implémentée dans {@code placement} ({@code placement.PlacementRoadmapState}) : le package {@code roadmap}
 * ne dépend pas de {@code placement} (seul {@code placement} dépend de {@code roadmap} ; vérifié par
 * {@code PackageDependenciesTest}).
 */
public interface LearnerPlacements {

    /**
     * Dernier positionnement de l'apprenant sur la roadmap {@code roadmapId} (vide s'il ne l'a jamais passé) :
     * une requête au plus.
     */
    Optional<Placement> placementOf(String userId, String roadmapId);

    /** Date à laquelle l'apprenant a ignoré le questionnaire de cette roadmap ({@code null} sinon) : une requête. */
    Instant skippedAt(String userId, String roadmapId);

    /** La roadmap a-t-elle un questionnaire de positionnement (aucune requête) ? */
    boolean questionnaireAvailable(String roadmapId);

    /** {@code courseIds} : cours validés par ce positionnement ; {@code summary} : niveau affiché sur la roadmap. */
    record Placement(Set<String> courseIds, RoadmapResponse.PlacementSummary summary) {
    }
}
