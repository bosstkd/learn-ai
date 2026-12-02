package com.learnai.placement;

import com.learnai.placement.PlacementAssessment.DomainAssessment;
import com.learnai.roadmap.RoadmapService;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Dernier résultat de positionnement d'un apprenant sur une roadmap (un document par apprenant et par roadmap,
 * remplacé à chaque passage). {@code key} ({@code _id}) = {@link #key(String, String)} : l'identifiant de
 * l'apprenant pour la roadmap par défaut (format d'origine, aucune migration), {@code userId|roadmapId} sinon.
 * {@code roadmapId} : absent (= roadmap par défaut) pour les résultats antérieurs.
 * {@code questionnaireVersion} : version du questionnaire passée ({@link PlacementQuestionnaire#version()},
 * copie en base dans {@code placement_questionnaires}) ; absente pour les résultats antérieurs au versionnement.
 */
@Document(collection = "placement_results")
public record PlacementResult(
        @Id String key,
        String questionnaireId,
        String questionnaireVersion,
        Map<String, String> answers,
        String goalId,
        String levelId,
        String levelTitle,
        List<DomainAssessment> domains,
        List<CourseRef> placementCourses,
        StartingPoint startingPoint,
        Instant completedAt,
        String roadmapId) {

    /** Clé d'un document par apprenant et par roadmap (aussi utilisée par {@link PlacementSkip}). */
    public static String key(String userId, String roadmapId) {
        String roadmap = RoadmapService.roadmapIdOrDefault(roadmapId);
        return RoadmapService.DEFAULT_ROADMAP_ID.equals(roadmap) ? userId : userId + "|" + roadmap;
    }

    public record CourseRef(String id, String title) {
    }

    /** Premier cours à suivre après positionnement ({@code null} si toute la roadmap est validée). */
    public record StartingPoint(String stepId, String stepTitle, String courseId, String courseTitle) {
    }
}
