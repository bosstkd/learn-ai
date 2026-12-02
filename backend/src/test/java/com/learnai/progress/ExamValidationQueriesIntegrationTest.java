package com.learnai.progress;

import com.learnai.roadmap.ProgressStatus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.learnai.placement.PlacementResult;
import com.learnai.placement.PlacementResultRepository;
import com.learnai.placement.PlacementSkipRepository;
import com.learnai.roadmap.RoadmapService;
import com.learnai.support.InMemoryMongo;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/**
 * Dettes « Double chargement de la roadmap » et « Pas de transaction MongoDB » : la validation par examen lit la
 * progression et le positionnement une seule fois, calcule l'état « après » en mémoire et écrit par un upsert
 * atomique (aucune lecture-modification-écriture du document de progression).
 */
@SpringBootTest
class ExamValidationQueriesIntegrationTest {

    private static final String USER = "0123456789abcdef01234567";

    @DynamicPropertySource
    static void mongoProperties(DynamicPropertyRegistry registry) {
        InMemoryMongo.register(registry);
    }

    @Autowired
    private ProgressService progressService;

    @Autowired
    private RoadmapService roadmapService;

    @MockitoSpyBean
    private CourseProgressRepository progress;

    @MockitoSpyBean
    private PlacementResultRepository placements;

    @MockitoSpyBean
    private PlacementSkipRepository skips;

    @BeforeEach
    @AfterEach
    void clean() {
        progress.deleteAll();
        placements.deleteAll();
        roadmapService.roadmapFor(USER); // structure en cache
        clearInvocations(progress, placements, skips);
    }

    @Test
    void validationReadsTheLearnerStateOnceAndWritesOnce() {
        CourseValidation validation = progressService.validateByExam(USER, "python-basics");

        assertThat(validation.courseId()).isEqualTo("python-basics");
        verify(progress, times(1)).findByUserId(USER);
        verify(placements, times(1)).findById(USER);
        verify(skips, never()).findById(anyString());
        verify(progress, never()).findByUserIdAndCourseId(anyString(), anyString());
        verify(progress, never()).save(org.mockito.ArgumentMatchers.any(CourseProgress.class));
        assertThat(progress.findByUserIdAndCourseId(USER, "python-basics").orElseThrow().getStatus())
                .isEqualTo(ProgressStatus.VALIDATED);
    }

    @Test
    void theStateAfterValidationIsComputedLikeAFreshReload() {
        for (String c : List.of("python-basics", "python-data-structures", "python-oop-and-modules")) {
            progressService.validateByExam(USER, c);
        }
        CourseValidation last = progressService.validateByExam(USER, "python-numpy-pandas");
        assertThat(last.stepValidated()).isTrue();
        assertThat(last.unlockedSteps()).extracting(CourseValidation.UnlockedStep::id).containsExactly("mathematics");
        assertThat(roadmapService.roadmapFor(USER).steps().get(1).status().name()).isEqualTo("AVAILABLE");
    }

    @Test
    void aCourseValidatedByPlacementBecomesValidatedByExam() {
        placements.save(new PlacementResult(USER, "q", null, Map.of(), "goal", "PROGRAMMER", "Programmer", List.of(),
                List.of(new PlacementResult.CourseRef("python-basics", "Python Basics")), null, Instant.now(), null));
        CourseValidation validation = progressService.validateByExam(USER, "python-basics");
        assertThat(validation.unlockedSteps()).isEmpty();
        assertThat(roadmapService.roadmapFor(USER).steps().get(0).courses().get(0).validatedByPlacement()).isFalse();
    }

    private static final List<String> PYTHON = List.of("python-basics", "python-data-structures",
            "python-oop-and-modules", "python-numpy-pandas");

    private PlacementResult placementValidating(List<String> courses) {
        return new PlacementResult(USER, "q", null, Map.of(), "goal", "PROGRAMMER", "Programmer", List.of(),
                courses.stream().map(c -> new PlacementResult.CourseRef(c, c)).toList(), null, Instant.now(), null);
    }

    /**
     * Course avec un nouveau positionnement : l'accès au cours de mathématiques ne tient qu'au positionnement
     * (module Python validé) ; l'apprenant repasse le questionnaire entre le contrôle d'accès et l'écriture de la
     * validation. La validation est annulée et le cours reste verrouillé.
     */
    @Test
    void aValidationRacingWithANewPlacementThatLocksTheCourseIsRolledBack() {
        placements.save(placementValidating(PYTHON));
        RoadmapService.LearnerRoadmap snapshot = roadmapService.learnerRoadmapForCourse(USER, "math-linear-algebra");
        placements.save(placementValidating(List.of())); // nouveau positionnement, plus rien de validé

        assertThatThrownBy(() -> progressService.validateByExam(USER, snapshot, "math-linear-algebra"))
                .isInstanceOf(com.learnai.course.CourseLockedException.class);
        assertThat(progress.findByUserIdAndCourseId(USER, "math-linear-algebra")).isEmpty();
        assertThat(roadmapService.roadmapFor(USER).steps().get(1).status().name()).isEqualTo("LOCKED");
    }

    @Test
    void aRolledBackValidationRestoresThePreviousDocument() {
        placements.save(placementValidating(PYTHON));
        RoadmapService.LearnerRoadmap snapshot = roadmapService.learnerRoadmapForCourse(USER, "math-linear-algebra");
        placements.save(placementValidating(List.of()));
        // Document antérieur (ancien format) relu par la validation : il doit être rétabli tel quel.
        CourseProgress legacy = new CourseProgress(USER, "math-linear-algebra", ProgressStatus.VALIDATED,
                Instant.parse("2026-01-01T00:00:00Z"), ProgressSource.PLACEMENT);
        progress.save(legacy);

        assertThatThrownBy(() -> progressService.validateByExam(USER, snapshot, "math-linear-algebra"))
                .isInstanceOf(com.learnai.course.CourseLockedException.class);
        CourseProgress restored = progress.findByUserIdAndCourseId(USER, "math-linear-algebra").orElseThrow();
        assertThat(restored.getSource()).isEqualTo(ProgressSource.PLACEMENT);
        assertThat(restored.getUpdatedAt()).isEqualTo(Instant.parse("2026-01-01T00:00:00Z"));
        assertThat(restored.learningStatus()).isNull();
    }

    @Test
    void aNewPlacementThatKeepsTheCourseAccessibleKeepsTheValidation() {
        placements.save(placementValidating(PYTHON));
        RoadmapService.LearnerRoadmap snapshot = roadmapService.learnerRoadmapForCourse(USER, "math-linear-algebra");
        placements.save(placementValidating(List.of("python-basics", "python-data-structures",
                "python-oop-and-modules", "python-numpy-pandas", "math-calculus")));
        clearInvocations(placements);

        CourseValidation validation = progressService.validateByExam(USER, snapshot, "math-linear-algebra");
        assertThat(validation.stepId()).isEqualTo("mathematics");
        verify(placements, times(1)).findById(USER); // relecture après l'écriture
        assertThat(progress.findByUserIdAndCourseId(USER, "math-linear-algebra").orElseThrow().getStatus())
                .isEqualTo(ProgressStatus.VALIDATED);
    }

    @Test
    void theRecheckIsSkippedWhenAccessDoesNotDependOnThePlacement() {
        placements.save(placementValidating(List.of("math-calculus")));
        clearInvocations(placements);
        progressService.validateByExam(USER, "python-basics");
        verify(placements, times(1)).findById(USER); // lecture initiale seulement
    }

    @Test
    void aStartedCourseIsUpdatedInPlace() {
        progress.save(new CourseProgress(USER, "python-basics", ProgressStatus.STARTED, Instant.now()));
        progressService.validateByExam(USER, "python-basics");
        List<CourseProgress> stored = progress.findByUserId(USER);
        assertThat(stored).hasSize(1);
        assertThat(stored.get(0).getStatus()).isEqualTo(ProgressStatus.VALIDATED);
        assertThat(stored.get(0).getSource()).isEqualTo(ProgressSource.LEARNING);
        assertThat(stored.get(0).learningStatus()).isEqualTo(ProgressStatus.VALIDATED);
    }

    @Test
    void simultaneousValidationsAndStartsLeaveOneValidatedDocument() throws Exception {
        List<Object> results = concurrently(12, () -> Thread.currentThread().getId() % 3 == 0
                ? progressService.start(USER, "python-basics")
                : progressService.validateByExam(USER, "python-basics"));
        assertThat(results).hasSize(12);
        List<CourseProgress> stored = progress.findByUserId(USER);
        assertThat(stored).hasSize(1);
        assertThat(stored.get(0).getStatus()).isEqualTo(ProgressStatus.VALIDATED);
    }

    static <T> List<T> concurrently(int count, Callable<T> call) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(count);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return call.call();
                }));
            }
            start.countDown();
            List<T> values = new ArrayList<>();
            for (Future<T> f : futures) {
                values.add(f.get());
            }
            return values;
        } finally {
            pool.shutdownNow();
        }
    }
}
