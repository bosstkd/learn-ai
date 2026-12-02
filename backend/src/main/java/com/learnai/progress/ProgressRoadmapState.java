package com.learnai.progress;

import com.learnai.roadmap.LearnerProgress;
import com.learnai.roadmap.ProgressStatus;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Implémentation de {@link LearnerProgress} sur {@code course_progress} (une requête). */
@Component
public class ProgressRoadmapState implements LearnerProgress {

    private final CourseProgressRepository repository;

    public ProgressRoadmapState(CourseProgressRepository repository) {
        this.repository = repository;
    }

    @Override
    public Map<String, ProgressStatus> learningStatuses(String userId) {
        return learningStatuses(repository.findByUserId(userId));
    }

    /**
     * Statut par cours (fonction pure) : VALIDATED l'emporte sur STARTED ; un document de l'ancien format validé
     * par positionnement ne compte que pour son statut antérieur ({@link CourseProgress#learningStatus()}).
     */
    public static Map<String, ProgressStatus> learningStatuses(List<CourseProgress> documents) {
        Map<String, ProgressStatus> statuses = new HashMap<>();
        for (CourseProgress p : documents) {
            ProgressStatus status = p.learningStatus();
            if (status != null) {
                statuses.merge(p.getCourseId(), status, (a, b) -> a == ProgressStatus.VALIDATED ? a : b);
            }
        }
        return statuses;
    }
}
