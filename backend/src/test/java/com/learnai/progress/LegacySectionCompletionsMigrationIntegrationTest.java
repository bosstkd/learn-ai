package com.learnai.progress;

import static org.assertj.core.api.Assertions.assertThat;

import com.learnai.activity.ActivityKind;
import com.learnai.activity.LearningDay;
import com.learnai.activity.LearningDaysRebuild;
import com.learnai.support.SharedContextIntegrationTest;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.List;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.mongodb.core.MongoTemplate;

/**
 * Story #161 : les sections lues avant la story #156 (ni état « terminée », ni date) reçoivent l'état terminé et les
 * dates connues du cours, relues par la reconstitution des jours d'apprentissage.
 */
class LegacySectionCompletionsMigrationIntegrationTest extends SharedContextIntegrationTest {

    @Autowired
    private MongoTemplate mongo;
    @Autowired
    private LegacySectionCompletionsMigration migration;
    @Autowired
    private LearningDaysRebuild rebuild;

    private final String user = "legacy-" + System.nanoTime();
    private final Instant started = Instant.parse("2026-03-02T10:00:00Z");
    private final Instant lastRead = Instant.parse("2026-03-05T18:00:00Z");

    @BeforeEach
    void legacyDocuments() {
        mongo.getCollection("course_progress").insertOne(new Document("userId", user).append("courseId", "python-basics")
                .append("status", "STARTED").append("updatedAt", Date.from(started)));
        mongo.getCollection("course_section_reads").insertOne(new Document("_id", user + "|python-basics")
                .append("userId", user).append("courseId", "python-basics").append("readSections", List.of(1, 2, 3))
                .append("updatedAt", Date.from(lastRead)));
        // document récent : une fin déjà vue (story #156) => jamais touché
        mongo.getCollection("course_section_reads").insertOne(new Document("_id", user + "|python-data-structures")
                .append("userId", user).append("courseId", "python-data-structures").append("readSections", List.of(1, 2))
                .append("completedSections", List.of(1)).append("completionDates", List.of(Date.from(lastRead)))
                .append("updatedAt", Date.from(lastRead)));
        // jamais lu : rien à faire
        mongo.getCollection("course_section_reads").insertOne(new Document("_id", user + "|empty")
                .append("userId", user).append("courseId", "empty").append("readSections", List.of()));
    }

    private Document reading(String course) {
        return mongo.getCollection("course_section_reads").find(new Document("_id", user + "|" + course)).first();
    }

    @Test
    void legacyReadSectionsBecomeCompletedWithTheKnownDatesAndTheMigrationIsIdempotent() {
        assertThat(migration.migrate()).isGreaterThanOrEqualTo(1);
        Document legacy = reading("python-basics");
        assertThat(legacy.getList("completedSections", Integer.class)).containsExactly(1, 2, 3);
        assertThat(legacy.getList("completionDates", Date.class)).containsExactly(Date.from(started),
                Date.from(lastRead));
        assertThat(legacy.getBoolean("legacyCompletion")).isTrue();

        Document recent = reading("python-data-structures");
        assertThat(recent.getList("completedSections", Integer.class)).containsExactly(1);
        assertThat(recent.get("legacyCompletion")).isNull();
        assertThat(reading("empty").get("completedSections")).isNull();

        assertThat(migration.migrate()).isZero(); // rejouée : plus rien
        assertThat(reading("python-basics").getList("completionDates", Date.class)).hasSize(2);
    }

    @Test
    void theRebuildFindsTheDaysOfTheLegacySectionCompletions() {
        migration.migrate();
        rebuild.rebuild(List.of(new LearningDaysRebuild.Source("course_section_reads", "completionDates",
                ActivityKind.SECTION_COMPLETED)), null);
        for (Instant at : List.of(started, lastRead)) {
            String day = LocalDate.ofInstant(at, ZoneOffset.UTC).toString();
            LearningDay found = mongo.findById(LearningDay.key(user, day), LearningDay.class);
            assertThat(found).as(day).isNotNull();
            assertThat(found.kinds()).contains(ActivityKind.SECTION_COMPLETED);
        }
    }

    @Test
    void knownDatesArePure() {
        Date a = Date.from(started);
        Date b = Date.from(lastRead);
        assertThat(LegacySectionCompletionsMigration.completionDates(3, a, b)).containsExactly(a, b);
        assertThat(LegacySectionCompletionsMigration.completionDates(1, a, b)).containsExactly(a);
        assertThat(LegacySectionCompletionsMigration.completionDates(2, b, a)).containsExactly(a); // début postérieur
        assertThat(LegacySectionCompletionsMigration.completionDates(2, null, null)).isEmpty();
        assertThat(LegacySectionCompletionsMigration.completionDates(2, a, a)).containsExactly(a);
    }
}
