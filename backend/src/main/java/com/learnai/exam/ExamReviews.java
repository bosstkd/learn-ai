package com.learnai.exam;

import com.learnai.roadmap.LearnerReviews;
import java.time.Clock;
import java.util.Collection;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Révisions dues, lues dans les échéances ({@link ExamReviewSchedules}, collection {@code exam_review_schedules}) :
 * implémentation de {@link LearnerReviews}. Une requête filtrée côté serveur (échéance passée, cours demandés),
 * au plus un document par cours : le volume ne dépend plus du nombre de tentatives de l'apprenant.
 */
@Component
public class ExamReviews implements LearnerReviews {

    private final ExamReviewSchedules schedules;
    private final Clock clock;

    public ExamReviews(ExamReviewSchedules schedules, Clock clock) {
        this.schedules = schedules;
        this.clock = clock;
    }

    @Override
    public List<Review> dueReviews(String userId, Collection<String> courseIds) {
        return schedules.due(userId, courseIds, clock.instant()).stream()
                .map(s -> new Review(s.courseId(), s.dueAt(),
                        s.lastScorePercent() == null ? 0 : s.lastScorePercent()))
                .toList();
    }
}
