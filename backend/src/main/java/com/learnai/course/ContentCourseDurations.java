package com.learnai.course;

import com.learnai.course.CourseContentRepository.DurationOnly;
import com.learnai.roadmap.CourseDuration;
import com.learnai.roadmap.CourseDurations;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Parts « lecture » et « pratique » de la durée des cours, calculées à partir de leur contenu (une requête par projection). */
@Component
public class ContentCourseDurations implements CourseDurations {

    private final CourseContentRepository repository;

    public ContentCourseDurations(CourseContentRepository repository) {
        this.repository = repository;
    }

    @Override
    public Map<String, CourseDuration> durationsByCourse(Collection<String> courseIds) {
        Map<String, CourseDuration> durations = new HashMap<>();
        for (DurationOnly content : repository.findByIdIn(courseIds)) {
            if (content.getDurationMinutes() != null && content.getPracticeMinutes() != null) {
                durations.put(content.getId(),
                        CourseDuration.content(content.getDurationMinutes(), content.getPracticeMinutes()));
            } else {
                // Document antérieur aux champs (base non rechargée) : calcul à partir des sections.
                repository.findById(content.getId()).ifPresent(full -> durations.put(full.getId(),
                        CourseDuration.content(full.getDurationMinutes(), full.getPracticeMinutes())));
            }
        }
        return durations;
    }
}
