package com.learnai.progress;

import java.util.List;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface CourseProgressRepository extends MongoRepository<CourseProgress, String> {

    List<CourseProgress> findByUserId(String userId);

    List<CourseProgress> findByUserIdAndSource(String userId, ProgressSource source);
}
