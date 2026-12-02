package com.learnai.exam;

import com.learnai.roadmap.LearnerReviews;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** Révisions dues, calculées depuis {@code exam_attempts} (une requête) : implémentation de {@link LearnerReviews}. */
@Component
public class ExamReviews implements LearnerReviews {

    private final ExamAttemptRepository attempts;
    private final Clock clock;

    public ExamReviews(ExamAttemptRepository attempts, Clock clock) {
        this.attempts = attempts;
        this.clock = clock;
    }

    @Override
    public List<Review> dueReviews(String userId) {
        return dueReviews(attempts.findByUserIdOrderByAttemptedAtAsc(userId), clock.instant());
    }

    static List<Review> dueReviews(List<ExamAttempt> attemptsOfUser, Instant now) {
        Map<String, List<ExamAttempt>> byCourse = attemptsOfUser.stream()
                .collect(Collectors.groupingBy(ExamAttempt::courseId));
        List<Review> due = new ArrayList<>();
        byCourse.forEach((courseId, list) -> {
            ExamHistory history = ExamHistory.of(list, now);
            if (history.reviewDue()) {
                due.add(new Review(courseId, history.nextReviewAt(), history.lastScorePercent()));
            }
        });
        return due;
    }
}
