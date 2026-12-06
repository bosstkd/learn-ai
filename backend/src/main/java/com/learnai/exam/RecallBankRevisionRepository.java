package com.learnai.exam;

import java.util.List;
import org.springframework.data.mongodb.repository.MongoRepository;

/** Journal des versions des banques de rappel (story #111). */
public interface RecallBankRevisionRepository extends MongoRepository<RecallBankRevision, String> {

    List<RecallBankRevision> findByCourseIdOrderByRecordedAtDesc(String courseId);
}
