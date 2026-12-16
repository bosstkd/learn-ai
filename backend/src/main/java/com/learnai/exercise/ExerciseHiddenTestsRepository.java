package com.learnai.exercise;

import org.springframework.data.mongodb.repository.MongoRepository;

/** Story #249 : tests cachés par cours ({@link ExerciseHiddenTests}). */
public interface ExerciseHiddenTestsRepository extends MongoRepository<ExerciseHiddenTests, String> {
}
