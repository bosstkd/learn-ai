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

    private final PlacementQuestionnaires questionnaires;

    public PlacementRoadmapState(PlacementResultRepository resultRepository, PlacementSkipRepository skipRepository,
                                 PlacementQuestionnaires questionnaires) {
        this.resultRepository = resultRepository;
        this.skipRepository = skipRepository;
        this.questionnaires = questionnaires;
    }

    /** Aucune requête pour une roadmap sans questionnaire (aucun résultat possible). */
    @Override
    public Optional<Placement> placementOf(String userId, String roadmapId) {
        if (!questionnaireAvailable(roadmapId)) {
            return Optional.empty();
        }
        return resultRepository.findById(PlacementResult.key(userId, roadmapId)).map(PlacementRoadmapState::toPlacement);
    }

    @Override
    public Instant skippedAt(String userId, String roadmapId) {
        if (!questionnaireAvailable(roadmapId)) {
            return null;
        }
        return skipRepository.findById(PlacementResult.key(userId, roadmapId)).map(PlacementSkip::skippedAt).orElse(null);
    }

    @Override
    public boolean questionnaireAvailable(String roadmapId) {
        return questionnaires.find(roadmapId).isPresent();
    }

    static Placement toPlacement(PlacementResult r) {
        Set<String> courseIds = r.placementCourses() == null ? Set.of()
                : r.placementCourses().stream().map(PlacementResult.CourseRef::id).collect(Collectors.toSet());
        return new Placement(courseIds, new PlacementSummary(r.levelId(), r.levelTitle(), r.completedAt()));
    }
}
