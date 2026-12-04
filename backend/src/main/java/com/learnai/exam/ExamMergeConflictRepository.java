package com.learnai.exam;

import org.springframework.data.mongodb.repository.MongoRepository;

public interface ExamMergeConflictRepository extends MongoRepository<ExamMergeConflict, String> {
}
