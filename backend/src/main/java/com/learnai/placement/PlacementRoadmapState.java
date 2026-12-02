package com.learnai.placement;

import com.learnai.roadmap.LearnerPlacements;
import com.learnai.roadmap.RoadmapResponse.PlacementSummary;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** Fournit à la roadmap l'état de positionnement d'un apprenant (implémentation de {@link LearnerPlacements}). */
@Component
public class PlacementRoadmapState implements LearnerPlacements {

    private final PlacementResultRepository resultRepository;
    private final PlacementSkipRepository skipRepository;

    public PlacementRoadmapState(PlacementResultRepository resultRepository, PlacementSkipRepository skipRepository) {
        this.resultRepository = resultRepository;
        this.skipRepository = skipRepository;
    }

    @Override
    public Optional<Placement> placementOf(String userId) {
        return resultRepository.findById(userId).map(PlacementRoadmapState::toPlacement);
    }

    @Override
    public Instant skippedAt(String userId) {
        return skipRepository.findById(userId).map(PlacementSkip::skippedAt).orElse(null);
    }

    static Placement toPlacement(PlacementResult r) {
        Set<String> courseIds = r.placementCourses() == null ? Set.of()
                : r.placementCourses().stream().map(PlacementResult.CourseRef::id).collect(Collectors.toSet());
        return new Placement(courseIds, new PlacementSummary(r.levelId(), r.levelTitle(), r.completedAt()));
    }
}
