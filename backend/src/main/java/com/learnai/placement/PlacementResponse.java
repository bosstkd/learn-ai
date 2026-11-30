package com.learnai.placement;

import com.learnai.placement.PlacementAssessment.DomainAssessment;
import com.learnai.placement.PlacementResult.CourseRef;
import com.learnai.placement.PlacementResult.StartingPoint;
import java.time.Instant;
import java.util.List;

/**
 * Niveau de départ attribué. {@code placementValidatedCourses} : cours marqués « validés par positionnement »
 * lors de ce passage (hors cours déjà validés par examen). {@code masteryThresholdPercent} : score de
 * validation d'un module.
 */
public record PlacementResponse(LevelView level, GoalView goal, List<DomainAssessment> domains,
                                List<CourseRef> placementValidatedCourses, StartingPoint startingPoint,
                                Instant completedAt, int masteryThresholdPercent) {

    public record LevelView(String id, String title, String description) {
    }

    public record GoalView(String id, String label, String focus) {
    }
}
