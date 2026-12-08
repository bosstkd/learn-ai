package com.learnai.exam;

import java.util.List;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface ExamQuestionRemovalRepository extends MongoRepository<ExamQuestionRemoval, String> {

    List<ExamQuestionRemoval> findByCourseId(String courseId);

    void deleteByCourseId(String courseId);
}
