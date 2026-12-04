package com.learnai.exam;

import org.springframework.data.mongodb.repository.MongoRepository;

public interface ExamReviewScheduleRepository extends MongoRepository<ExamReviewSchedule, String> {
}
