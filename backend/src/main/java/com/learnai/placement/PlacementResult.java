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
 * remplacé à chaque passage). {@code key} ({@code _id}) = {@link #key(String, String)} = {@code userId|roadmapId}
 * pour TOUTES les roadmaps, la roadmap par défaut comprise (les anciennes clés = identifiant seul ont été
 * converties par {@link PlacementKeyMigration}). {@code roadmapId} : toujours renseigné ; absent (= roadmap par
 * défaut) seulement dans un document antérieur pas encore migré.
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

    /** Séparateur entre l'apprenant et la roadmap dans {@link #key}. */
    public static final String KEY_SEPARATOR = "|";

    /**
     * Clé d'un document par apprenant et par roadmap (aussi utilisée par {@link PlacementSkip}) : toujours
     * {@code userId|roadmapId} ({@code roadmapId} absent = roadmap par défaut). Jamais un ObjectId : la clé
     * contient toujours le séparateur.
     */
    public static String key(String userId, String roadmapId) {
        return userId + KEY_SEPARATOR + RoadmapService.roadmapIdOrDefault(roadmapId);
    }

    /** Apprenant d'une clé {@link #key} (clé ancienne sans séparateur = l'apprenant lui-même). */
    public static String userIdOf(String key) {
        int separator = key.lastIndexOf(KEY_SEPARATOR);
        return separator < 0 ? key : key.substring(0, separator);
    }

    public record CourseRef(String id, String title) {
    }

    /** Premier cours à suivre après positionnement ({@code null} si toute la roadmap est validée). */
    public record StartingPoint(String stepId, String stepTitle, String courseId, String courseTitle) {
    }
}
