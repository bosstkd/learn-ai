package com.learnai.exam;

import java.util.List;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface ExamAttemptRepository extends MongoRepository<ExamAttempt, String> {

    List<ExamAttempt> findByUserIdAndCourseIdOrderByAttemptedAtAsc(String userId, String courseId);

    List<ExamAttempt> findByUserIdOrderByAttemptedAtAsc(String userId);
}
