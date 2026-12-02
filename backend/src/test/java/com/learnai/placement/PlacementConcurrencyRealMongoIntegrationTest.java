package com.learnai.placement;

import static com.learnai.placement.PlacementAnswers.answers;
import static org.assertj.core.api.Assertions.assertThat;

import com.learnai.support.RealMongo;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.junit.jupiter.api.condition.EnabledIf;

/**
 * Envois simultanés du questionnaire sur un VRAI MongoDB (upserts concurrents du même {@code _id}) : aucune
 * erreur, un seul résultat. Ignoré sans Docker ; exécuté par la CI (mongo:7 et mongo:4.4).
 */
@EnabledIf("com.learnai.support.RealMongo#available")
@SpringBootTest
class PlacementConcurrencyRealMongoIntegrationTest {

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        RealMongo.register(registry);
    }

    @Autowired
    private PlacementService placementService;

    @Autowired
    private PlacementResultRepository results;

    @BeforeEach
    void clean() {
        results.deleteAll();
    }

    @RepeatedTest(5)
    void simultaneousFirstSubmissionsAllSucceed() throws Exception {
        String user = "0123456789abcdef" + Long.toHexString(System.nanoTime() & 0xffffffffL);
        ExecutorService pool = Executors.newFixedThreadPool(10);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<PlacementResponse>> futures = new ArrayList<>();
            for (int i = 0; i < 10; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return placementService.submit(user, null, answers("llm-apps", 5, 5, 0, 0));
                }));
            }
            start.countDown();
            for (Future<PlacementResponse> f : futures) {
                assertThat(f.get().level().id()).isEqualTo("QUANTITATIVE");
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(results.findById(PlacementResult.key(user, null))).isPresent();
        assertThat(results.count()).isEqualTo(1);
    }
}
