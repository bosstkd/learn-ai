package com.learnai.exam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.learnai.progress.CourseProgress;
import com.learnai.progress.CourseProgressRepository;
import com.learnai.roadmap.ProgressStatus;
import com.learnai.roadmap.RoadmapResponse;
import com.learnai.roadmap.RoadmapService;
import com.learnai.support.InMemoryMongo;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/**
 * Dette « Une requête de plus par roadmap » : les révisions dues viennent des échéances
 * ({@code exam_review_schedules}, un document par apprenant+cours, filtré côté serveur), plus des tentatives.
 */
@SpringBootTest
class ExamReviewSchedulesIntegrationTest {

    private static final String USER = "0123456789abcdef0123cafe";
    private static final Instant NOW = Instant.now().truncatedTo(ChronoUnit.MILLIS);

    @DynamicPropertySource
    static void mongoProperties(DynamicPropertyRegistry registry) {
        InMemoryMongo.register(registry);
    }

    @Autowired
    private ExamReviewSchedules schedules;

    @Autowired
    private ExamReviewScheduleRepository stored;

    @Autowired
    private ExamReviewScheduleMigration migration;

    @MockitoSpyBean
    private ExamAttemptRepository attempts;

    @MockitoSpyBean
    private MongoTemplate mongo;

    @Autowired
    private CourseProgressRepository progress;

    @Autowired
    private RoadmapService roadmapService;

    @BeforeEach
    @AfterEach
    void clean() {
        stored.deleteAll();
        attempts.deleteAll();
        progress.deleteAll();
        roadmapService.roadmapFor(USER); // structure en cache
        clearInvocations(attempts, mongo);
    }

    private static ExamAttempt attempt(String user, String course, Instant at, boolean passed) {
        return new ExamAttempt(null, user, course, at, passed ? 4 : 1, 4, passed ? 100 : 25, passed, List.of(),
                List.of());
    }

    private static ExamHistory history(Instant... passedAt) {
        return ExamHistory.of(java.util.Arrays.stream(passedAt).map(at -> attempt(USER, "c", at, true)).toList(),
                NOW);
    }

    @Test
    void anOlderComputationNeverOverwritesANewerOne() {
        Instant first = NOW.minus(Duration.ofDays(10));
        Instant second = NOW.minus(Duration.ofDays(2));
        assertThat(schedules.record(USER, "python-basics", history(first, second))).isTrue();
        // Écriture concurrente retardataire, calculée sans la dernière tentative : ignorée.
        assertThat(schedules.record(USER, "python-basics", history(first))).isFalse();
        // Même tentative recalculée : rien à réécrire.
        assertThat(schedules.record(USER, "python-basics", history(first, second))).isFalse();
        ExamReviewSchedule schedule = stored.findById(ExamReviewSchedule.key(USER, "python-basics")).orElseThrow();
        assertThat(schedule.lastAttemptAt()).isEqualTo(second);
        assertThat(schedule.reviewLevel()).isEqualTo(2);
        assertThat(schedule.attempts()).isEqualTo(2);
        // Une tentative plus récente remplace l'échéance.
        Instant third = NOW.minus(Duration.ofHours(1));
        assertThat(schedules.record(USER, "python-basics", history(first, second, third))).isTrue();
        assertThat(stored.findById(ExamReviewSchedule.key(USER, "python-basics")).orElseThrow().lastAttemptAt())
                .isEqualTo(third);
        assertThat(stored.count()).isEqualTo(1);
    }

    @Test
    void onlyDueSchedulesOfTheRequestedCoursesAreRead() {
        schedules.record(USER, "python-basics", history(NOW.minus(Duration.ofDays(5))));          // due depuis 4 j
        schedules.record(USER, "python-data-structures", history(NOW.minus(Duration.ofDays(2)))); // due depuis 1 j
        schedules.record(USER, "math-calculus", history(NOW.minus(Duration.ofHours(1))));         // pas encore due
        schedules.record(USER, "ml-fundamentals", history(NOW.minus(Duration.ofDays(9))));        // non demandé
        schedules.record("other-user", "python-basics", history(NOW.minus(Duration.ofDays(9))));  // autre apprenant

        List<ExamReviewSchedule> due = schedules.due(USER,
                List.of("python-basics", "python-data-structures", "math-calculus"), NOW);
        assertThat(due).extracting(ExamReviewSchedule::courseId)
                .containsExactly("python-basics", "python-data-structures");
        clearInvocations(mongo);
        assertThat(schedules.due(USER, List.of(), NOW)).isEmpty();
        verify(mongo, never()).find(any(Query.class), any());
    }

    @Test
    void theRoadmapReadsSchedulesOfValidatedCoursesOnlyAndNeverTheAttempts() {
        Instant at = NOW.minus(Duration.ofDays(5));
        for (int i = 0; i < 30; i++) { // historique volumineux : sans effet sur la lecture de la roadmap
            attempts.insert(attempt(USER, "python-basics", at.minusSeconds(i), i % 3 != 0));
        }
        attempts.insert(attempt(USER, "python-data-structures", at, true));
        migration.migrate();
        clearInvocations(attempts, mongo);

        // Aucun cours validé : aucune lecture des échéances.
        assertThat(roadmapService.roadmapFor(USER).reviews()).isEmpty();
        verify(mongo, never()).find(any(Query.class), org.mockito.ArgumentMatchers.eq(ExamReviewSchedule.class));

        progress.save(new CourseProgress(USER, "python-basics", ProgressStatus.VALIDATED, at));
        RoadmapResponse roadmap = roadmapService.roadmapFor(USER);
        // python-data-structures a une échéance due mais n'est pas validé : non demandé, non affiché.
        assertThat(roadmap.reviews()).extracting(RoadmapResponse.DueReview::courseId)
                .containsExactly("python-basics");
        verify(mongo).find(any(Query.class), org.mockito.ArgumentMatchers.eq(ExamReviewSchedule.class));
        verifyNoInteractions(attempts);
        verify(mongo, never()).find(any(Query.class), org.mockito.ArgumentMatchers.eq(ExamAttempt.class));
        verify(mongo, never()).find(any(Query.class), org.mockito.ArgumentMatchers.eq(ExamAttempt.class),
                anyString());
    }

    @Test
    void theMigrationComputesOneSchedulePerLearnerAndCourseAndIsIdempotent() {
        Instant at = NOW.minus(Duration.ofDays(20));
        attempts.insert(attempt(USER, "python-basics", at, true));
        attempts.insert(attempt(USER, "python-basics", at.plus(Duration.ofDays(1)), true)); // à l'échéance
        attempts.insert(attempt(USER, "python-basics", at.plus(Duration.ofDays(2)), false)); // échec : niveau 0
        attempts.insert(attempt(USER, "math-calculus", at, false));
        attempts.insert(attempt("another-learner", "python-basics", at, true));

        assertThat(migration.migrate()).isEqualTo(3);
        ExamReviewSchedule python = stored.findById(ExamReviewSchedule.key(USER, "python-basics")).orElseThrow();
        assertThat(python.reviewLevel()).isZero();
        assertThat(python.dueAt()).isEqualTo(at.plus(Duration.ofDays(3)));
        assertThat(python.lastScorePercent()).isEqualTo(25);
        assertThat(python.attempts()).isEqualTo(3);
        assertThat(stored.findById(ExamReviewSchedule.key(USER, "math-calculus")).orElseThrow().dueAt()).isNull();
        assertThat(stored.findById(ExamReviewSchedule.key("another-learner", "python-basics"))).isPresent();

        assertThat(migration.migrate()).isZero(); // rejouée : rien à écrire
        assertThat(stored.count()).isEqualTo(3);
    }
}
