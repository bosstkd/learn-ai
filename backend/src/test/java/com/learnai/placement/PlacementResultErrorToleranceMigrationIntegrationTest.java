package com.learnai.placement;

import static org.assertj.core.api.Assertions.assertThat;

import com.learnai.migration.DataMigrationRunner;
import com.learnai.placement.PlacementAssessment.DomainAssessment;
import com.learnai.placement.PlacementResult.CourseRef;
import com.learnai.progress.CourseProgressRepository;
import com.learnai.support.InMemoryMongo;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Migration 007 : les résultats passés avec 3 questions par thème (3/3 exigé à l'époque) profitent de la tolérance
 * d'une erreur, comme les nouveaux passages (4/5).
 */
@SpringBootTest
class PlacementResultErrorToleranceMigrationIntegrationTest {

    private static final String TWO_OF_THREE = "aaaaaaaaaaaaaaaaaaaaaaab";
    private static final String ONE_OF_THREE = "bbbbbbbbbbbbbbbbbbbbbbbc";

    @DynamicPropertySource
    static void mongoProperties(DynamicPropertyRegistry registry) {
        InMemoryMongo.register(registry);
    }

    @Autowired
    private MongoTemplate mongo;

    @Autowired
    private PlacementResultErrorToleranceMigration migration;

    @Autowired
    private PlacementQuestionnaireHistory history;

    @Autowired
    private PlacementQuestionnaireRegistry registry;

    @Autowired
    private PlacementResultRepository results;

    @Autowired
    private CourseProgressRepository progress;

    private String oldVersion;

    @BeforeEach
    void clean() {
        results.deleteAll();
        progress.deleteAll();
        PlacementQuestionnaireHistory.Entry old = history.of("ai-engineer").get(0);
        oldVersion = old.version();
        registry.register(oldVersion, old.definition());
    }

    private static Document domain(String id, String stepId, int correct, String mastery) {
        return new Document("_id", id).append("label", id).append("stepId", stepId).append("correctAnswers", correct)
                .append("knowledgeQuestions", 3).append("scorePercent", correct * 100 / 3).append("mastery", mastery);
    }

    /** Ancien résultat (questionnaire à 3 questions/thème, versionné par la migration 003). */
    private void insertOld(String user, int programmingCorrect, String completedAt) {
        mongo.getCollection("placement_results").insertOne(new Document("_id", new ObjectId(user))
                .append("questionnaireId", "ai-engineer-placement").append("questionnaireVersion", oldVersion)
                .append("answers", new Document("goal", "ml-engineer")).append("goalId", "ml-engineer")
                .append("levelId", "BEGINNER").append("levelTitle", "Beginner")
                .append("domains", List.of(domain("programming", "python", programmingCorrect, "NONE"),
                        domain("math", "mathematics", 3, "MASTERED"), domain("ml", "machine-learning", 0, "NONE"),
                        domain("dl", "deep-learning", 1, "NONE")))
                .append("placementCourses", List.of(new Document("_id", "math-linear-algebra").append("title", "Linear Algebra")))
                .append("completedAt", Date.from(Instant.parse(completedAt))));
    }

    @Test
    void anOldResultWithOneMistakeIsUpgradedAndOneWithTwoMistakesIsNot() {
        insertOld(TWO_OF_THREE, 2, "2026-11-30T10:00:00Z");
        insertOld(ONE_OF_THREE, 1, "2026-11-30T11:00:00Z");

        assertThat(migration.migrate()).isEqualTo(1);

        PlacementResult upgraded = results.findById(TWO_OF_THREE).orElseThrow();
        assertThat(upgraded.domains()).extracting(DomainAssessment::mastery)
                .containsExactly(Mastery.MASTERED, Mastery.MASTERED, Mastery.NONE, Mastery.NONE);
        assertThat(upgraded.domains().get(0).scorePercent()).isEqualTo(66);
        // Python + maths maîtrisés consécutivement : niveau 2 de la version passée.
        assertThat(upgraded.levelId()).isEqualTo("QUANTITATIVE");
        assertThat(upgraded.levelTitle()).isEqualTo("Quantitative programmer");
        List<String> ids = upgraded.placementCourses().stream().map(CourseRef::id).toList();
        assertThat(ids).startsWith("python-basics", "python-data-structures", "python-oop-and-modules",
                "python-numpy-pandas").contains("math-linear-algebra");
        assertThat(upgraded.placementCourses().get(0).title()).isEqualTo("Python Basics");
        assertThat(upgraded.startingPoint()).isNotNull();
        assertThat(upgraded.startingPoint().stepId()).isEqualTo("machine-learning");

        PlacementResult untouched = results.findById(ONE_OF_THREE).orElseThrow();
        assertThat(untouched.domains().get(0).mastery()).isEqualTo(Mastery.NONE);
        assertThat(untouched.levelId()).isEqualTo("BEGINNER");
        assertThat(untouched.placementCourses()).extracting(CourseRef::id).containsExactly("math-linear-algebra");

        // Idempotente.
        assertThat(migration.migrate()).isZero();
    }

    @Test
    void aCourseAlreadyValidatedByExamIsNotAddedToThePlacement() {
        insertOld(TWO_OF_THREE, 2, "2026-11-30T10:00:00Z");
        progress.save(new com.learnai.progress.CourseProgress(TWO_OF_THREE, "python-basics",
                com.learnai.roadmap.ProgressStatus.VALIDATED, Instant.parse("2026-11-29T10:00:00Z")));

        assertThat(migration.migrate()).isEqualTo(1);
        assertThat(results.findById(TWO_OF_THREE).orElseThrow().placementCourses()).extracting(CourseRef::id)
                .doesNotContain("python-basics").contains("python-data-structures");
    }

    @Test
    void theMigrationIsJournaledAfterTheVersionOne() {
        assertThat(PlacementResultErrorToleranceMigration.ID).startsWith("007-")
                .isGreaterThan(PlacementResultVersionMigration.ID);
        assertThat(mongo.getCollection(DataMigrationRunner.COLLECTION)
                .find(new Document("_id", PlacementResultErrorToleranceMigration.ID)).first()).isNotNull();
    }
}
