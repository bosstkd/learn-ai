package com.learnai.progress;

import com.learnai.course.LearnerCoursePositions;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Position de lecture lue dans {@code course_progress} ({@code lastSection}, {@code lastSectionScroll}, ancre {@code lastSectionBlock*} ; 1 requête
 * par apprenant et cours).
 */
@Component
public class ProgressCoursePositions implements LearnerCoursePositions {

    private final CourseProgressRepository progress;

    public ProgressCoursePositions(CourseProgressRepository progress) {
        this.progress = progress;
    }

    @Override
    public Optional<Position> position(String userId, String courseId) {
        return progress.findByUserIdAndCourseId(userId, courseId)
                .filter(p -> p.getLastSection() != null)
                .map(p -> new Position(p.getLastSection(), p.getLastSectionScroll(), p.lastSectionAnchor()));
    }
}
