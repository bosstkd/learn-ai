package com.learnai.placement;

import org.springframework.data.mongodb.repository.MongoRepository;

public interface PlacementResultRepository extends MongoRepository<PlacementResult, String> {
}
