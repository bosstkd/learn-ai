package com.learnai.flashcard;

import static org.assertj.core.api.Assertions.assertThat;

import com.learnai.progress.CourseProgress;
import com.learnai.progress.CourseProgressRepository;
import com.learnai.roadmap.ProgressStatus;
import com.learnai.support.RealMongo;
import java.time.Instant;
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
 * Révisions de flashcards sur un VRAI MongoDB (story #24) : insertion (clé unique) puis remplacement conditionnel
 * ({@code reviews} inchangé) en concurrence, plafond journalier atomique (story #98), et index du paquet. Ignoré sans Docker ni serveur externe.
 */
@EnabledIf("com.learnai.support.RealMongo#available")
@SpringBootTest
class FlashcardRealMongoIntegrationTest {

    private static final String USER = "0123456789abcdef0124real";
    private static final String COURSE = "python-basics";

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        RealMongo.register(registry);
    }

    @Autowired
    private FlashcardService service;

    @Autowired
    private ReviewStateRepository states;

    @Autowired
    private CourseProgressRepository progress;

    @Autowired
    private MongoTemplate mongo;

    @Autowired
    private NewCardQuota quota;

    @BeforeEach
    @AfterEach
    void clean() {
        states.deleteAll();
        mongo.remove(new org.springframework.data.mongodb.core.query.Query(), FlashcardStateBackups.COLLECTION);
        progress.deleteAll();
        mongo.remove(new org.springframework.data.mongodb.core.query.Query(), NewCardQuota.Counter.class);
    }

    /** Story #98 : plafond de nouvelles cartes réservé par un findAndModify conditionnel, jamais dépassé. */
    @Test
    void theDailyQuotaOfNewCardsIsNeverExceededUnderConcurrency() throws Exception {
        assertThat(FlashcardIntegrationTest.concurrentReservations(quota, USER, 32, 5)).isEqualTo(5);
        assertThat(quota.used(USER, java.time.ZoneOffset.UTC)).isEqualTo(5);
        assertThat(mongo.getCollection("flashcard_new_card_quotas").listIndexes().map(d -> d.getString("name")))
                .contains("ttl_flashcard_new_card_quotas");
    }

    @Test
    void simultaneousReviewsOfTheSameCardCountOnce() throws Exception {
        progress.save(new CourseProgress(USER, COURSE, ProgressStatus.VALIDATED, Instant.now()));
        String cardId = Flashcard.idOf(COURSE, "types");
        assertThat(FlashcardIntegrationTest.concurrentReviews(service, USER, cardId)).isEqualTo(1);
        ReviewState stored = states.findById(ReviewState.key(USER, cardId)).orElseThrow();
        states.save(new ReviewState(stored.id(), USER, cardId, COURSE, stored.repetitions(), stored.intervalDays(),
                stored.easeFactor(), Instant.now().minusSeconds(60), stored.lastReviewedAt(), stored.lastRating(),
                stored.reviews()));
        assertThat(FlashcardIntegrationTest.concurrentReviews(service, USER, cardId)).isEqualTo(1);
        assertThat(states.findById(stored.id()).orElseThrow().reviews()).isEqualTo(2);
    }

    @Test
    void theDeckIsReadThroughItsIndexes() {
        assertThat(mongo.getCollection("flashcards").listIndexes().map(d -> d.getString("name")))
                .contains("ix_flashcards_course");
        assertThat(mongo.getCollection("flashcard_review_states").listIndexes().map(d -> d.getString("name")))
                .contains("ix_flashcard_review_states_user_course");
        Document plan = mongo.getCollection("flashcard_review_states")
                .find(new Document("userId", USER).append("courseId", new Document("$in", java.util.List.of(COURSE))))
                .explain();
        assertThat(plan.toJson()).contains("IXSCAN").contains("ix_flashcard_review_states_user_course");
    }

    /** Plafond journalier : la requête unique (cours OU introduites aujourd'hui) passe par les deux index. */
    @Test
    void theDailyLimitQueryUsesAnIndexForEachBranch() {
        assertThat(mongo.getCollection("flashcard_review_states").listIndexes().map(d -> d.getString("name")))
                .contains("ix_flashcard_review_states_user_introduced", "ix_flashcard_review_states_card");
        Document query = new Document("userId", USER).append("$or", java.util.List.of(
                new Document("courseId", new Document("$in", java.util.List.of(COURSE))),
                new Document("introducedAt", new Document("$gte", java.util.Date.from(Instant.now())))));
        String plan = mongo.getCollection("flashcard_review_states").find(query).explain().toJson();
        assertThat(plan).contains("IXSCAN").doesNotContain("COLLSCAN");
        progress.save(new CourseProgress(USER, COURSE, ProgressStatus.VALIDATED, Instant.now()));
        assertThat(service.due(USER, null).dueCount()).isPositive();
    }
}
