package com.learnai.placement;

import com.learnai.placement.PlacementAssessment.DomainAssessment;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Dernier résultat de positionnement d'un apprenant (un document par apprenant, remplacé à chaque passage).
 * {@code questionnaireVersion} : version du questionnaire passée ({@link PlacementQuestionnaire#version()},
 * copie en base dans {@code placement_questionnaires}) ; absente pour les résultats antérieurs au versionnement.
 */
@Document(collection = "placement_results")
public record PlacementResult(
        @Id String userId,
        String questionnaireId,
        String questionnaireVersion,
        Map<String, String> answers,
        String goalId,
        String levelId,
        String levelTitle,
        List<DomainAssessment> domains,
        List<CourseRef> placementCourses,
        StartingPoint startingPoint,
        Instant completedAt) {

    public record CourseRef(String id, String title) {
    }

    /** Premier cours à suivre après positionnement ({@code null} si toute la roadmap est validée). */
    public record StartingPoint(String stepId, String stepTitle, String courseId, String courseTitle) {
    }
}
