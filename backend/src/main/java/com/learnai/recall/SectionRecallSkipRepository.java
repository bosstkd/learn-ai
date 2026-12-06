package com.learnai.recall;

import java.util.List;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface SectionRecallSkipRepository extends MongoRepository<SectionRecallSkip, String> {

    boolean existsByUserIdAndCourseIdAndSection(String userId, String courseId, int section);

    List<SectionRecallSkip> findByUserIdAndCourseId(String userId, String courseId);
}
