package com.learnai.exercise;

import org.springframework.data.mongodb.repository.MongoRepository;

public interface CodeExerciseResultRepository extends MongoRepository<CodeExerciseResult, String> {
}
