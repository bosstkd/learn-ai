package com.learnai.exam;

import static org.assertj.core.api.Assertions.assertThat;

import com.learnai.support.RealMongo;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.bson.Document;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Échéances de révision sur un VRAI MongoDB (story #89) : upsert conditionnel (une écriture plus ancienne échoue
 * sur l'index unique de {@code _id} et n'écrase rien, y compris en concurrence) et lecture des échéances dues par
 * l'index {@code ix_exam_review_schedules_user_due} (IXSCAN). Ignoré sans Docker ni serveur externe.
 */
@EnabledIf("com.learnai.support.RealMongo#available")
@SpringBootTest
class ExamReviewSchedulesRealMongoIntegrationTest {

    private static final String USER = "0123456789abcdef0123real";
    private static final Instant NOW = Instant.now().truncatedTo(ChronoUnit.MILLIS);

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        RealMongo.register(registry);
    }

    @Autowired
    private ExamReviewSchedules schedules;

    @Autowired
    private ExamReviewScheduleRepository stored;

    @Autowired
    private MongoTemplate mongo;

    @BeforeEach
    @AfterEach
    void clean() {
        stored.deleteAll();
    }

    private static ExamHistory passedOnDays(int count) {
        List<ExamAttempt> attempts = new ArrayList<>();
        Instant at = NOW.minus(Duration.ofDays(200));
        for (int i = 0; i < count; i++) {
            attempts.add(new ExamAttempt(null, USER, "python-basics", at, 4, 4, 100, true, List.of(), List.of()));
            at = ExamHistory.of(attempts, at).nextReviewAt();
        }
        return ExamHistory.of(attempts, NOW);
    }

    @Test
    void simultaneousRecordsKeepTheScheduleOfTheLatestAttempt() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(8);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Boolean>> futures = new ArrayList<>();
            for (int i = 1; i <= 8; i++) {
                ExamHistory history = passedOnDays(i);
                futures.add(pool.submit(() -> {
                    start.await();
                    return schedules.record(USER, "python-basics", history);
                }));
            }
            start.countDown();
            for (Future<Boolean> f : futures) {
                f.get(); // aucune exception (DuplicateKey absorbée)
            }
        } finally {
            pool.shutdownNow();
        }
        ExamHistory latest = passedOnDays(8);
        ExamReviewSchedule schedule = stored.findById(ExamReviewSchedule.key(USER, "python-basics")).orElseThrow();
        assertThat(schedule.lastAttemptAt()).isEqualTo(latest.lastAttemptAt());
        assertThat(schedule.reviewLevel()).isEqualTo(latest.reviewLevel());
        assertThat(schedule.attempts()).isEqualTo(8);
        assertThat(schedules.record(USER, "python-basics", passedOnDays(3))).isFalse();
        assertThat(stored.count()).isEqualTo(1);
    }

    @Test
    void dueSchedulesAreReadThroughTheIndex() {
        schedules.record(USER, "python-basics", passedOnDays(1));
        assertThat(schedules.due(USER, List.of("python-basics", "math-calculus"), NOW))
                .extracting(ExamReviewSchedule::courseId).containsExactly("python-basics");

        Document explain = mongo.getCollection("exam_review_schedules")
                .find(new Document("userId", USER).append("dueAt", new Document("$lte", java.util.Date.from(NOW)))
                        .append("courseId", new Document("$in", List.of("python-basics"))))
                .sort(new Document("dueAt", 1)).explain();
        assertThat(explain.toJson()).contains("IXSCAN").contains("ix_exam_review_schedules_user_due");
    }
}
