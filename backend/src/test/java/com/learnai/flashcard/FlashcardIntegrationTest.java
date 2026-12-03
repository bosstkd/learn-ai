package com.learnai.flashcard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.exam.ExamCatalog;
import com.learnai.progress.CourseProgress;
import com.learnai.progress.CourseProgressRepository;
import com.learnai.roadmap.ProgressStatus;
import com.learnai.support.Accounts;
import com.learnai.support.InMemoryMongo;
import com.learnai.support.RecordingMailer;
import com.learnai.support.Sessions;
import com.learnai.user.UserRepository;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

/** Story #24 : paquet déduit des cours validés, session du jour, auto-évaluation SM-2, compteur du tableau de bord. */
@SpringBootTest
@AutoConfigureMockMvc
class FlashcardIntegrationTest {

    private static final String COURSE = "python-basics";

    @DynamicPropertySource
    static void mongoProperties(DynamicPropertyRegistry registry) {
        InMemoryMongo.register(registry);
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private RecordingMailer mailer;

    @Autowired
    private ObjectMapper json;

    @Autowired
    private UserRepository users;

    @Autowired
    private CourseProgressRepository progress;

    @Autowired
    private ReviewStateRepository states;

    @Autowired
    private FlashcardRepository cards;

    @Autowired
    private FlashcardSeeder seeder;

    @Autowired
    private ExamCatalog exams;

    @Autowired
    private FlashcardService service;

    private String userId;
    private String token;

    @BeforeEach
    void setUp() throws Exception {
        users.deleteAll();
        progress.deleteAll();
        states.deleteAll();
        MvcResult registered = Accounts.register(mvc, mailer, "flash@example.com", "secret123456");
        userId = json.readTree(registered.getResponse().getContentAsString()).at("/user/id").asText();
        token = Sessions.token(registered);
    }

    private void validate(String courseId) {
        progress.save(new CourseProgress(userId, courseId, ProgressStatus.VALIDATED, Instant.now()));
    }

    private JsonNode due() throws Exception {
        MvcResult r = mvc.perform(get("/api/reviews/due").cookie(Sessions.cookie(token)))
                .andExpect(status().isOk()).andReturn();
        return json.readTree(r.getResponse().getContentAsString());
    }

    private int dashboardCount() throws Exception {
        MvcResult r = mvc.perform(get("/api/roadmap").cookie(Sessions.cookie(token)))
                .andExpect(status().isOk()).andReturn();
        return json.readTree(r.getResponse().getContentAsString()).get("flashcardsDue").asInt();
    }

    private ResultActions rate(String cardId, String rating) throws Exception {
        return mvc.perform(post("/api/reviews/" + cardId).cookie(Sessions.cookie(token))
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("rating", rating))));
    }

    @Test
    void everyExamQuestionIsSeededAsAFlashcardIdempotently() {
        int questions = exams.all().values().stream().mapToInt(e -> e.questions().size()).sum();
        assertThat(cards.count()).isEqualTo(questions);
        assertThat(seeder.load()).isZero();
        Flashcard card = cards.findById(Flashcard.idOf(COURSE, "types")).orElseThrow();
        assertThat(card.back()).isEqualTo("float");
    }

    @Test
    void theDeckIsEmptyUntilACourseIsValidated() throws Exception {
        JsonNode session = due();
        assertThat(session.get("dueCount").asInt()).isZero();
        assertThat(session.get("cards")).isEmpty();
        assertThat(dashboardCount()).isZero();
        rate(Flashcard.idOf(COURSE, "types"), "GOOD").andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Validate this course to add its flashcards to your deck."));
    }

    @Test
    void validatingACourseAddsItsFlashcardsAndARatingSchedulesTheNextReview() throws Exception {
        validate(COURSE);
        int bank = exams.find(COURSE).orElseThrow().questions().size();
        JsonNode session = due();
        assertThat(session.get("roadmapId").asText()).isEqualTo("ai-engineer");
        assertThat(session.get("dueCount").asInt()).isEqualTo(bank);
        assertThat(session.get("newCount").asInt()).isEqualTo(bank);
        JsonNode first = session.get("cards").get(0);
        assertThat(first.get("courseId").asText()).isEqualTo(COURSE);
        assertThat(first.get("courseTitle").asText()).isNotBlank();
        assertThat(first.get("isNew").asBoolean()).isTrue();
        assertThat(first.get("nextIntervals").get("GOOD").asInt()).isEqualTo(1);
        assertThat(dashboardCount()).isEqualTo(bank);

        String cardId = first.get("id").asText();
        Instant before = Instant.now();
        rate(cardId, "good").andExpect(status().isOk())
                .andExpect(jsonPath("$.rating").value("GOOD"))
                .andExpect(jsonPath("$.repetitions").value(1))
                .andExpect(jsonPath("$.intervalDays").value(1))
                .andExpect(jsonPath("$.easeFactor").value(2.5));
        ReviewState stored = states.findById(ReviewState.key(userId, cardId)).orElseThrow();
        LocalDate tomorrow = before.atZone(ZoneOffset.UTC).toLocalDate().plusDays(1);
        assertThat(stored.dueAt()).isIn(tomorrow.atStartOfDay(ZoneOffset.UTC).toInstant(),
                tomorrow.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant()); // minuit franchi pendant le test
        assertThat(stored.reviews()).isEqualTo(1);

        // Seules les cartes dont la date est atteinte sont présentées.
        assertThat(due().get("dueCount").asInt()).isEqualTo(bank - 1);
        assertThat(dashboardCount()).isEqualTo(bank - 1);
        rate(cardId, "EASY").andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("This flashcard is not due yet."));

        // Échéance atteinte : la carte revient, en tête de session, avec son état SM-2.
        states.save(new ReviewState(stored.id(), userId, cardId, COURSE, stored.repetitions(), stored.intervalDays(),
                stored.easeFactor(), Instant.now().minus(Duration.ofMinutes(1)), stored.lastReviewedAt(),
                stored.lastRating(), stored.reviews()));
        JsonNode again = due();
        assertThat(again.get("dueCount").asInt()).isEqualTo(bank);
        assertThat(again.get("cards").get(0).get("id").asText()).isEqualTo(cardId);
        assertThat(again.get("cards").get(0).get("isNew").asBoolean()).isFalse();
        assertThat(again.get("cards").get(0).get("state").get("repetitions").asInt()).isEqualTo(1);
        assertThat(again.get("cards").get(0).get("nextIntervals").get("GOOD").asInt()).isEqualTo(6);
        rate(cardId, "GOOD").andExpect(status().isOk()).andExpect(jsonPath("$.intervalDays").value(6))
                .andExpect(jsonPath("$.repetitions").value(2));
        assertThat(states.findById(stored.id()).orElseThrow().reviews()).isEqualTo(2);
        rate(cardId, "AGAIN").andExpect(status().isConflict());
    }

    @Test
    void invalidRequestsAreRejected() throws Exception {
        validate(COURSE);
        rate(Flashcard.idOf(COURSE, "types"), "perfect").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid rating."))
                .andExpect(jsonPath("$.errors.rating").value(InvalidRatingException.FIELD_MESSAGE));
        mvc.perform(post("/api/reviews/" + Flashcard.idOf(COURSE, "types")).cookie(Sessions.cookie(token)))
                .andExpect(status().isBadRequest());
        rate("python-basics:nope", "GOOD").andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Flashcard not found."));
        mvc.perform(get("/api/reviews/due").param("roadmapId", "unknown").cookie(Sessions.cookie(token)))
                .andExpect(status().isNotFound());
        assertThat(states.count()).isZero();
    }

    @Test
    void reviewsRequireASession() throws Exception {
        mvc.perform(get("/api/reviews/due")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/reviews/" + Flashcard.idOf(COURSE, "types")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"rating\":\"GOOD\"}")).andExpect(status().isUnauthorized());
    }

    @Test
    void eachLearnerHasTheirOwnSchedule() throws Exception {
        validate(COURSE);
        String cardId = due().get("cards").get(0).get("id").asText();
        rate(cardId, "GOOD").andExpect(status().isOk());
        String otherToken = Sessions.token(Accounts.register(mvc, mailer, "other@example.com", "secret123456"));
        String otherId = users.findByEmail("other@example.com").orElseThrow().getId();
        progress.save(new CourseProgress(otherId, COURSE, ProgressStatus.VALIDATED, Instant.now()));
        MvcResult r = mvc.perform(get("/api/reviews/due").cookie(Sessions.cookie(otherToken)))
                .andExpect(status().isOk()).andReturn();
        JsonNode other = json.readTree(r.getResponse().getContentAsString());
        assertThat(other.get("newCount").asInt()).isEqualTo(other.get("dueCount").asInt());
        assertThat(other.get("cards").get(0).get("id").asText()).isEqualTo(cardId);
    }

    /** Révisions simultanées de la même carte (double clic, deux onglets) : une seule est comptée, les autres = 409. */
    @Test
    void concurrentReviewsOfTheSameCardCountOnce() throws Exception {
        validate(COURSE);
        String cardId = Flashcard.idOf(COURSE, "types");
        assertThat(concurrentReviews(service, userId, cardId)).isEqualTo(1); // nouvelle carte : insertion (clé unique)
        ReviewState stored = states.findById(ReviewState.key(userId, cardId)).orElseThrow();
        states.save(new ReviewState(stored.id(), userId, cardId, COURSE, stored.repetitions(), stored.intervalDays(),
                stored.easeFactor(), Instant.now().minusSeconds(60), stored.lastReviewedAt(), stored.lastRating(),
                stored.reviews()));
        assertThat(concurrentReviews(service, userId, cardId)).isEqualTo(1); // carte due : remplacement conditionnel
        ReviewState after = states.findById(stored.id()).orElseThrow();
        assertThat(after.reviews()).isEqualTo(2);
        assertThat(after.repetitions()).isEqualTo(2);
    }

    /** Huit révisions GOOD simultanées de la carte ; renvoie le nombre de révisions acceptées. */
    static int concurrentReviews(FlashcardService service, String userId, String cardId) throws Exception {
        int threads = 8;
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(threads);
        java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
        try {
            java.util.List<java.util.concurrent.Future<Boolean>> results = new java.util.ArrayList<>();
            for (int i = 0; i < threads; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    try {
                        service.review(userId, cardId, "GOOD");
                        return true;
                    } catch (FlashcardNotDueException e) {
                        return false;
                    }
                }));
            }
            start.countDown();
            int ok = 0;
            for (java.util.concurrent.Future<Boolean> r : results) {
                ok += r.get() ? 1 : 0;
            }
            return ok;
        } finally {
            pool.shutdownNow();
        }
    }
}
