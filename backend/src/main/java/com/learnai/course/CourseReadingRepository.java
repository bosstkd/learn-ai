package com.learnai.course;

import org.springframework.data.mongodb.repository.MongoRepository;

public interface CourseReadingRepository extends MongoRepository<CourseReading, String> {
}
