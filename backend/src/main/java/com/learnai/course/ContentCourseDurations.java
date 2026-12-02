package com.learnai.course;

import com.learnai.course.CourseContentRepository.DurationOnly;
import com.learnai.roadmap.CourseDurations;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Durée des cours calculée à partir de leur contenu (une requête par projection). */
@Component
public class ContentCourseDurations implements CourseDurations {

    private final CourseContentRepository repository;

    public ContentCourseDurations(CourseContentRepository repository) {
        this.repository = repository;
    }

    @Override
    public Map<String, Integer> minutesByCourse(Collection<String> courseIds) {
        Map<String, Integer> minutes = new HashMap<>();
        for (DurationOnly content : repository.findByIdIn(courseIds)) {
            Integer stored = content.getDurationMinutes();
            // Document antérieur au champ (base non rechargée) : calcul à partir des sections.
            minutes.put(content.getId(), stored != null ? stored
                    : repository.findById(content.getId()).map(CourseContent::getDurationMinutes).orElse(0));
        }
        return minutes;
    }
}
