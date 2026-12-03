package com.learnai.progress;

import com.learnai.course.SectionReadCounts;
import com.learnai.roadmap.CourseActivity;
import com.learnai.roadmap.LearnerProgress;
import com.learnai.roadmap.ProgressStatus;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Implémentation de {@link LearnerProgress} sur {@code course_progress} (une requête), plus, si un cours a été
 * ouvert, le nombre de sections lues tiré de la SEULE liste {@code course_section_reads} et des sections actuelles
 * du cours ({@link SectionReadCounts}, 2 requêtes ; story #94 : plus de copie dans {@code course_progress}).
 */
@Component
public class ProgressRoadmapState implements LearnerProgress {

    private final CourseProgressRepository repository;
    private final SectionReadCounts readCounts;

    public ProgressRoadmapState(CourseProgressRepository repository, SectionReadCounts readCounts) {
        this.repository = repository;
        this.readCounts = readCounts;
    }

    @Override
    public Map<String, ProgressStatus> learningStatuses(String userId) {
        return learningStatuses(repository.findByUserId(userId));
    }

    @Override
    public Learning learning(String userId) {
        List<CourseProgress> documents = repository.findByUserId(userId);
        List<String> opened = documents.stream().filter(p -> p.getLastSection() != null)
                .map(CourseProgress::getCourseId).toList();
        return new Learning(learningStatuses(documents), activity(documents, readCounts.of(userId, opened)));
    }

    /**
     * Lecture en cours par cours (fonction pure) : cours dont une section a été ouverte (story #25), avec le
     * nombre de sections lues de {@code counts} (cours absent = 0 / 0).
     */
    public static Map<String, CourseActivity> activity(List<CourseProgress> documents,
                                                       Map<String, SectionReadCounts.ReadCount> counts) {
        Map<String, CourseActivity> activity = new HashMap<>();
        for (CourseProgress p : documents) {
            if (p.getLastSection() != null) {
                SectionReadCounts.ReadCount count = counts.getOrDefault(p.getCourseId(),
                        new SectionReadCounts.ReadCount(0, 0));
                activity.put(p.getCourseId(), new CourseActivity(p.getLastSection(), p.getLastSectionAt(),
                        count.sectionsRead(), count.totalSections()));
            }
        }
        return activity;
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
