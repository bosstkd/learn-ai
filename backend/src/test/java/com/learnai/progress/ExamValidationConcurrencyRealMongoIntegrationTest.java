package com.learnai.progress;

import com.learnai.roadmap.ProgressStatus;

import static org.assertj.core.api.Assertions.assertThat;

import com.learnai.support.RealMongo;
import java.util.List;
import org.junit.jupiter.api.RepeatedTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.junit.jupiter.api.condition.EnabledIf;

/**
 * Validations par examen et débuts de cours simultanés sur un VRAI MongoDB (upserts concurrents sur l'index unique
 * user+course) : aucune erreur, un seul document VALIDATED. Ignoré sans Docker ni serveur externe (LEARNAI_TEST_MONGO) ; exécuté par la CI et par scripts/real-mongo-tests.sh.
 */
@EnabledIf("com.learnai.support.RealMongo#available")
@SpringBootTest
class ExamValidationConcurrencyRealMongoIntegrationTest {

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        RealMongo.register(registry);
    }

    @Autowired
    private ProgressService progressService;

    @Autowired
    private CourseProgressRepository progress;

    @RepeatedTest(5)
    void simultaneousValidationsAllSucceed() throws Exception {
        String user = "0123456789abcdef" + Long.toHexString(System.nanoTime() & 0xffffffffL);
        List<Object> results = ExamValidationQueriesIntegrationTest.concurrently(10,
                () -> Thread.currentThread().getId() % 4 == 0
                        ? progressService.start(user, "python-basics")
                        : progressService.validateByExam(user, "python-basics"));
        assertThat(results).hasSize(10);
        List<CourseProgress> stored = progress.findByUserId(user);
        assertThat(stored).hasSize(1);
        assertThat(stored.get(0).getStatus()).isEqualTo(ProgressStatus.VALIDATED);
    }
}
