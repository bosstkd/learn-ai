package com.learnai.roadmap;

import org.springframework.data.mongodb.repository.MongoRepository;

public interface RoadmapRepository extends MongoRepository<Roadmap, String> {
}
