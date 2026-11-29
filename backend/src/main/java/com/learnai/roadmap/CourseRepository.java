package com.learnai.roadmap;

import java.util.List;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface CourseRepository extends MongoRepository<Course, String> {

    List<Course> findByRoadmapIdOrderByOrderAsc(String roadmapId);

    void deleteByRoadmapIdAndIdNotIn(String roadmapId, Iterable<String> ids);
}
