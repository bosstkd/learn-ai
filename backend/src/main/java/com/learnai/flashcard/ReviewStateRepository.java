package com.learnai.flashcard;

import java.util.Collection;
import java.util.List;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface ReviewStateRepository extends MongoRepository<ReviewState, String> {

    List<ReviewState> findByUserIdAndCourseIdIn(String userId, Collection<String> courseIds);
}
