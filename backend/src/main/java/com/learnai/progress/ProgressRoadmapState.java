package com.learnai.progress;

import com.learnai.roadmap.CourseActivity;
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

    @Override
    public Learning learning(String userId) {
        List<CourseProgress> documents = repository.findByUserId(userId);
        return new Learning(learningStatuses(documents), activity(documents));
    }

    /** Lecture en cours par cours (fonction pure) : cours dont une section a été ouverte (story #25). */
    public static Map<String, CourseActivity> activity(List<CourseProgress> documents) {
        Map<String, CourseActivity> activity = new HashMap<>();
        for (CourseProgress p : documents) {
            if (p.getLastSection() != null) {
                activity.put(p.getCourseId(), new CourseActivity(p.getLastSection(), p.getLastSectionAt(),
                        orZero(p.getSectionsRead()), orZero(p.getTotalSections())));
            }
        }
        return activity;
    }

    private static int orZero(Integer value) {
        return value == null ? 0 : value;
    }

    /**
     * Statut par cours (fonction pure) : VALIDATED l'emporte sur STARTED.
     */
    public static Map<String, ProgressStatus> learningStatuses(List<CourseProgress> documents) {
        Map<String, ProgressStatus> statuses = new HashMap<>();
        for (CourseProgress p : documents) {
            ProgressStatus status = p.getStatus();
            if (status != null) {
                statuses.merge(p.getCourseId(), status, (a, b) -> a == ProgressStatus.VALIDATED ? a : b);
            }
        }
        return statuses;
    }
}
