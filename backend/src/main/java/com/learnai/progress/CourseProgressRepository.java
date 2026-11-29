package com.learnai.progress;

import java.util.List;
import java.util.Optional;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface CourseProgressRepository extends MongoRepository<CourseProgress, String> {

    List<CourseProgress> findByUserId(String userId);

    Optional<CourseProgress> findByUserIdAndCourseId(String userId, String courseId);

    List<CourseProgress> findByUserIdAndSource(String userId, ProgressSource source);
}
