package com.learnai.roadmap;

import static org.assertj.core.api.Assertions.assertThat;

import com.learnai.support.InMemoryMongo;
import java.util.HashMap;
import java.util.Map;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Dette « Index composés non testés » : les index composés non uniques qui servent au chargement de la roadmap
 * sont créés au démarrage avec les bonnes clés, dans le bon ordre (vérifié aussi sur un vrai MongoDB par
 * {@code RealMongoIntegrationTest}, avec le plan d'exécution des requêtes).
 */
@SpringBootTest
class RoadmapIndexesIntegrationTest {

    @DynamicPropertySource
    static void mongoProperties(DynamicPropertyRegistry registry) {
        InMemoryMongo.register(registry);
    }

    @Autowired
    private MongoTemplate mongo;

    private Map<String, Document> indexes(String collection) {
        Map<String, Document> byName = new HashMap<>();
        for (Document index : mongo.getCollection(collection).listIndexes()) {
            byName.put(index.getString("name"), index);
        }
        return byName;
    }

    private static void assertKeys(Document index, String... fields) {
        assertThat(index).isNotNull();
        Document key = index.get("key", Document.class);
        assertThat(key.keySet()).containsExactly(fields);
        key.values().forEach(direction -> assertThat(((Number) direction).intValue()).isEqualTo(1));
        assertThat(index.getBoolean("unique", false)).isFalse();
    }

    @Test
    void stepsAreIndexedByRoadmapThenOrder() {
        assertKeys(indexes("steps").get("ix_steps_roadmap_order"), "roadmapId", "order");
    }

    @Test
    void coursesAreIndexedByRoadmapStepThenOrder() {
        assertKeys(indexes("courses").get("ix_courses_roadmap_step_order"), "roadmapId", "stepId", "order");
    }

    @Test
    void progressIsUniquePerUserAndCourse() {
        Document index = indexes("course_progress").get("uk_progress_user_course");
        assertThat(index).isNotNull();
        assertThat(index.get("key", Document.class).keySet()).containsExactly("userId", "courseId");
        assertThat(index.getBoolean("unique")).isTrue();
    }

    @Test
    void examAttemptsAreIndexedByUserCourseThenDate() {
        Document index = indexes("exam_attempts").get("ix_exam_attempts_user_course_date");
        assertThat(index).isNotNull();
        assertThat(index.get("key", Document.class).keySet()).containsExactly("userId", "courseId", "attemptedAt");
    }

    @Test
    void reviewSchedulesAreIndexedByUserThenDueDate() {
        Document index = indexes("exam_review_schedules").get("ix_exam_review_schedules_user_due");
        assertThat(index).isNotNull();
        assertThat(index.get("key", Document.class).keySet()).containsExactly("userId", "dueAt");
    }
}
