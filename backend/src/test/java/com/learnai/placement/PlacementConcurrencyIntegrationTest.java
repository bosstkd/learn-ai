package com.learnai.placement;

import static com.learnai.placement.PlacementAnswers.answers;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.learnai.progress.CourseProgressRepository;
import com.learnai.roadmap.RoadmapService;
import com.learnai.support.InMemoryMongo;
import java.util.ArrayList;
import java.util.List;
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
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.repository.CrudRepository;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/**
 * Envois simultanés du questionnaire par le même apprenant : aucune erreur, un seul résultat complet (celui du
 * dernier envoi), aucune écriture dans {@code course_progress} (pas de conflit sur l'index utilisateur + cours).
 */
@SpringBootTest
class PlacementConcurrencyIntegrationTest {

    private static final String USER = "0123456789abcdef0123cccc";

    @DynamicPropertySource
    static void mongoProperties(DynamicPropertyRegistry registry) {
        InMemoryMongo.register(registry);
    }

    @MockitoSpyBean
    private PlacementResultRepository results;

    @Autowired
    private PlacementSkipRepository skips;

    @Autowired
    private CourseProgressRepository progress;

    @Autowired
    private PlacementService placementService;

    @Autowired
    private RoadmapService roadmapService;

    @BeforeEach
    @AfterEach
    void clean() {
        reset(results);
        results.deleteAll();
        skips.deleteAll();
        progress.deleteAll();
    }

    private <T> List<T> concurrently(int count, Callable<T> call) throws Exception {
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
                values.add(f.get()); // relance l'exception éventuelle
            }
            return values;
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void simultaneousSubmissionsOfTheSameLearnerAllSucceed() throws Exception {
        List<PlacementResponse> responses = concurrently(8,
                () -> placementService.submit(USER, null, answers("llm-apps", 5, 5, 0, 0)));

        assertThat(responses).allSatisfy(r -> assertThat(r.level().id()).isEqualTo("QUANTITATIVE"));
        assertThat(results.findAll()).hasSize(1);
        assertThat(progress.findByUserId(USER)).isEmpty();
        assertThat(roadmapService.roadmapFor(USER).progress().validatedCourses()).isEqualTo(8);
    }

    @Test
    void simultaneousDifferentSubmissionsLeaveOneConsistentResult() throws Exception {
        concurrently(6, () -> placementService.submit(USER, null,
                Thread.currentThread().getId() % 2 == 0 ? answers("llm-apps", 5, 5, 5, 5) : answers("understand", 0)));
        PlacementResult stored = results.findById(PlacementResult.key(USER, null)).orElseThrow();
        // Le dernier envoi l'emporte en entier : niveau et cours validés viennent du même passage.
        int expected = stored.levelId().equals("DEEP_LEARNER") ? 16 : 0;
        assertThat(stored.placementCourses()).hasSize(expected);
        assertThat(roadmapService.roadmapFor(USER).progress().validatedCourses()).isEqualTo(expected);
    }

    @Test
    @SuppressWarnings("unchecked")
    void aDuplicateKeyRaceIsRetriedOnce() {
        CrudRepository<PlacementSkip, String> repository = mock(CrudRepository.class);
        PlacementSkip skip = new PlacementSkip(USER, java.time.Instant.now());
        when(repository.save(skip))
                .thenThrow(new DuplicateKeyException("E11000 duplicate key error collection: placement_skips"))
                .thenReturn(skip);
        assertThat(PlacementService.saveConcurrently(repository, skip)).isSameAs(skip);
        verify(repository, times(2)).save(skip);
    }

    @Test
    void simultaneousSkipsAllSucceed() throws Exception {
        assertThat(concurrently(8, () -> placementService.skip(USER, null))).hasSize(8);
        assertThat(skips.findAll()).hasSize(1);
    }
}
