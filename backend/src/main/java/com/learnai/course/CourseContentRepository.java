package com.learnai.course;

import java.util.Collection;
import java.util.List;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface CourseContentRepository extends MongoRepository<CourseContent, String> {

    void deleteByIdNotIn(Iterable<String> ids);

    /** Durées seulement (projection : les sections ne sont pas lues). */
    List<DurationOnly> findByIdIn(Collection<String> ids);

    /** Contenus modifiés en ligne (story #30 ; projection sur l'identifiant). */
    List<IdOnly> findByEditedOnlineTrue();

    interface IdOnly {
        String getId();
    }

    interface DurationOnly {
        String getId();

        /** Temps de lecture. */
        Integer getDurationMinutes();

        Integer getPracticeMinutes();
    }
}
