package com.learnai.exam;

import com.learnai.roadmap.CourseDuration;
import com.learnai.roadmap.CourseDurations;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Part « examen » de la durée des cours : {@link ExamDefinition#MINUTES_PER_QUESTION} par question d'un passage,
 * d'après la banque EN BASE (story #99, {@link ExamBank#sizes} : 1 requête par construction du cache de
 * structure). Un cours sans question en base = 0.
 */
@Component
public class ExamCourseDurations implements CourseDurations {

    private final ExamBank bank;

    public ExamCourseDurations(ExamBank bank) {
        this.bank = bank;
    }

    @Override
    public Map<String, CourseDuration> durationsByCourse(Collection<String> courseIds) {
        Map<String, CourseDuration> durations = new HashMap<>();
        bank.sizes(courseIds).forEach((id, size) -> durations.put(id,
                CourseDuration.exam(Math.min(ExamDefinition.QUESTIONS_PER_ATTEMPT, size)
                        * ExamDefinition.MINUTES_PER_QUESTION)));
        return durations;
    }
}
