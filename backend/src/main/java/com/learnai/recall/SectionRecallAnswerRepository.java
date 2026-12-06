package com.learnai.recall;

import java.util.List;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface SectionRecallAnswerRepository extends MongoRepository<SectionRecallAnswer, String> {

    List<SectionRecallAnswer> findByUserIdAndCourseIdAndSection(String userId, String courseId, int section);

    List<SectionRecallAnswer> findByUserIdAndCourseId(String userId, String courseId);
}
