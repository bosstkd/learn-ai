package com.learnai.exam;

import com.learnai.migration.DataMigration;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Component;

/**
 * Calcule les échéances de révision ({@link ExamReviewSchedule}) des tentatives enregistrées avant leur
 * introduction : parcourt {@code exam_attempts} par apprenant, cours et date (flux, un couple en mémoire à la fois)
 * et enregistre l'échéance de chaque couple ({@link ExamReviewSchedules#record}, conditionnel : une échéance déjà
 * calculée depuis une tentative au moins aussi récente est gardée). Idempotente.
 */
@Component
public class ExamReviewScheduleMigration implements DataMigration {

    public static final String ID = "010-exam-review-schedules";

    private static final Logger LOG = LoggerFactory.getLogger(ExamReviewScheduleMigration.class);

    private final MongoTemplate mongo;
    private final ExamReviewSchedules schedules;
    private final Clock clock;

    public ExamReviewScheduleMigration(MongoTemplate mongo, ExamReviewSchedules schedules, Clock clock) {
        this.mongo = mongo;
        this.schedules = schedules;
        this.clock = clock;
    }

    @Override
    public String id() {
        return ID;
    }

    /** @return nombre d'échéances écrites */
    @Override
    public int migrate() {
        // Ordre de l'index ix_exam_attempts_user_course_date (pas de tri en mémoire) ; ExamHistory.of retrie.
        Query all = new Query().with(Sort.by(Sort.Order.asc("userId"), Sort.Order.asc("courseId"),
                Sort.Order.desc("attemptedAt")));
        int[] written = {0};
        List<ExamAttempt> group = new ArrayList<>();
        try (var stream = mongo.stream(all, ExamAttempt.class)) {
            stream.forEach(attempt -> {
                if (!group.isEmpty() && !(group.get(0).userId().equals(attempt.userId())
                        && group.get(0).courseId().equals(attempt.courseId()))) {
                    written[0] += flush(group);
                }
                group.add(attempt);
            });
        }
        written[0] += flush(group);
        if (written[0] > 0) {
            LOG.info("Review schedules computed for {} learner/course pair(s)", written[0]);
        }
        return written[0];
    }

    private int flush(List<ExamAttempt> group) {
        if (group.isEmpty()) {
            return 0;
        }
        ExamAttempt first = group.get(0);
        boolean written = schedules.record(first.userId(), first.courseId(),
                ExamHistory.of(List.copyOf(group), clock.instant()));
        group.clear();
        return written ? 1 : 0;
    }
}
