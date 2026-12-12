package com.learnai.migration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.learnai.placement.PlacementResultStepIdMigration;
import com.learnai.placement.PlacementResultVersionMigration;
import com.learnai.support.InMemoryMongo;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Journal des migrations : chaque migration s'exécute une fois par base, dans l'ordre de ses identifiants. */
@SpringBootTest
class DataMigrationRunnerIntegrationTest {

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        InMemoryMongo.register(registry);
    }

    @Autowired
    private DataMigrationRunner runner;

    @Autowired
    private MongoTemplate mongo;

    @Test
    void migrationsRanAtStartupAreJournaledAndNotRunAgain() {
        assertThat(runner.known()).containsExactly(PlacementResultStepIdMigration.ID,
                PlacementResultVersionMigration.ID, com.learnai.auth.UncheckedPasswordSessionsMigration.ID,
                com.learnai.placement.PlacementResultErrorToleranceMigration.ID,
                com.learnai.placement.PlacementKeyMigration.ID,
                com.learnai.placement.PlacementResultExactVersionMigration.ID,
                com.learnai.exam.ExamReviewScheduleMigration.ID,
                com.learnai.progress.ProgressSectionCopiesMigration.ID,
                com.learnai.activity.LearningDaysMigration.ID,
                com.learnai.activity.LearningDaysMoreSourcesMigration.ID,
                com.learnai.content.LocalizedContentMigration.ID,
                com.learnai.activity.StreakSectionCompletionsMigration.ID);
        assertThat(runner.known()).as("migrations 005 (story #90) et 006 (story #91) retirées")
                .doesNotContain("005-progress-legacy-placement-format",
                        com.learnai.mail.UnsealedOutboxPurge.REMOVED_MIGRATION);
        assertThat(runner.applied()).containsAll(runner.known());
        assertThat(runner.runPending()).isEmpty();

        Document entry = mongo.getCollection(DataMigrationRunner.COLLECTION)
                .find(new Document("_id", PlacementResultStepIdMigration.ID)).first();
        assertThat(entry).containsKeys("appliedAt", "changed");
    }

    @Test
    void aMigrationMissingFromTheJournalRunsOnceInIdOrder() {
        List<String> calls = new ArrayList<>();
        DataMigration second = migration("901-test-second", calls);
        DataMigration first = migration("900-test-first", calls);
        DataMigrationRunner local = new DataMigrationRunner(mongo, List.of(second, first), Clock.systemUTC());
        try {
            assertThat(local.runPending()).containsExactly("900-test-first", "901-test-second");
            assertThat(local.runPending()).isEmpty();
            assertThat(calls).containsExactly("900-test-first", "901-test-second");
        } finally {
            mongo.getCollection(DataMigrationRunner.COLLECTION)
                    .deleteMany(new Document("_id", new Document("$in", List.of("900-test-first", "901-test-second"))));
        }
    }

    @Test
    void aFailingMigrationIsNotJournaled() {
        DataMigration failing = new DataMigration() {
            public String id() { return "902-test-failing"; }
            public int migrate() { throw new IllegalStateException("boom"); }
        };
        DataMigrationRunner local = new DataMigrationRunner(mongo, List.of(failing), Clock.systemUTC());
        assertThatThrownBy(local::runPending).hasMessage("boom");
        assertThat(local.applied()).doesNotContain("902-test-failing");
    }

    @Test
    void duplicateIdsAreRejected() {
        List<String> calls = new ArrayList<>();
        assertThatThrownBy(() -> new DataMigrationRunner(mongo,
                List.of(migration("x", calls), migration("x", calls)), Clock.systemUTC()))
                .isInstanceOf(IllegalStateException.class);
    }

    private static DataMigration migration(String id, List<String> calls) {
        return new DataMigration() {
            public String id() { return id; }
            public int migrate() { calls.add(id); return 0; }
        };
    }
}
