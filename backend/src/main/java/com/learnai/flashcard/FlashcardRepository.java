package com.learnai.flashcard;

import java.util.Collection;
import java.util.List;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface FlashcardRepository extends MongoRepository<Flashcard, String> {

    List<Flashcard> findByCourseIdIn(Collection<String> courseIds);
}
