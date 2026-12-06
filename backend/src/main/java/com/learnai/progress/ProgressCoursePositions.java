package com.learnai.progress;

import com.learnai.course.LearnerCoursePositions;
import java.util.OptionalInt;
import org.springframework.stereotype.Component;

/** Position de lecture lue dans {@code course_progress.lastSection} (1 requête par apprenant et cours). */
@Component
public class ProgressCoursePositions implements LearnerCoursePositions {

    private final CourseProgressRepository progress;

    public ProgressCoursePositions(CourseProgressRepository progress) {
        this.progress = progress;
    }

    @Override
    public OptionalInt lastSection(String userId, String courseId) {
        return progress.findByUserIdAndCourseId(userId, courseId)
                .map(CourseProgress::getLastSection)
                .map(OptionalInt::of)
                .orElse(OptionalInt.empty());
    }
}
