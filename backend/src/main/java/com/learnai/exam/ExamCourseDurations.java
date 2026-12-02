package com.learnai.exam;

import com.learnai.roadmap.CourseDuration;
import com.learnai.roadmap.CourseDurations;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Part « examen » de la durée des cours : {@link ExamDefinition#MINUTES_PER_QUESTION} par question de l'examen
 * du cours (aucune requête : les examens sont en mémoire, {@link ExamCatalog}). Un cours sans examen = 0.
 */
@Component
public class ExamCourseDurations implements CourseDurations {

    private final ExamCatalog catalog;

    public ExamCourseDurations(ExamCatalog catalog) {
        this.catalog = catalog;
    }

    @Override
    public Map<String, CourseDuration> durationsByCourse(Collection<String> courseIds) {
        Map<String, CourseDuration> durations = new HashMap<>();
        for (String id : courseIds) {
            catalog.find(id).ifPresent(exam -> durations.put(id, CourseDuration.exam(exam.estimatedMinutes())));
        }
        return durations;
    }
}
