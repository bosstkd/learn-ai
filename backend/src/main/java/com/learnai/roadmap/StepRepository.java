package com.learnai.roadmap;

import java.util.List;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface StepRepository extends MongoRepository<Step, String> {

    List<Step> findByRoadmapIdOrderByOrderAsc(String roadmapId);

    void deleteByRoadmapIdAndIdNotIn(String roadmapId, Iterable<String> ids);
}
