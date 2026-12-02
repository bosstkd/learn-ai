package com.learnai.course;

import org.springframework.data.mongodb.repository.MongoRepository;

public interface CourseContentRepository extends MongoRepository<CourseContent, String> {

    void deleteByIdNotIn(Iterable<String> ids);
}
