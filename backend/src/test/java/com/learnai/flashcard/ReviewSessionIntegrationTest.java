package com.learnai.flashcard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.progress.CourseProgress;
import com.learnai.progress.CourseProgressRepository;
import com.learnai.roadmap.ProgressStatus;
import com.learnai.support.Accounts;
import com.learnai.support.InMemoryMongo;
import com.learnai.support.RecordingMailer;
import com.learnai.support.Sessions;
import com.learnai.user.UserRepository;
import jakarta.servlet.http.Cookie;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Story #125 : durée des séances de révision ENREGISTRÉE côté serveur (prouvée par les révisions enregistrées) et
 * budget par carte calibré sur ces mesures, exposé à l'écran de révision et à l'administration.
 */
@SpringBootTest(properties = {"app.admin.emails=owner@example.com", "app.flashcards.timing-cache-ttl=PT0S"})
@AutoConfigureMockMvc
class ReviewSessionIntegrationTest {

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
    private MongoTemplate mongo;

    @Autowired
    private ReviewSessions sessions;

    private String userId;
    private Cookie learner;

    @BeforeEach
    void setUp() throws Exception {
        users.deleteAll();
        progress.deleteAll();
        states.deleteAll();
        mongo.remove(new Query(), FlashcardStateBackups.COLLECTION);
        mongo.remove(new Query(), NewCardQuota.Counter.class);
        mongo.remove(new Query(), ReviewSession.class);
        sessions.clearCache();
        MvcResult registered = Accounts.register(mvc, mailer, "timing@example.com", "secret123456");
        userId = json.readTree(registered.getResponse().getContentAsString()).at("/user/id").asText();
        learner = Sessions.cookie(Sessions.token(registered));
    }

    private ResultActions record(Object body) throws Exception {
        return mvc.perform(post("/api/reviews/sessions").cookie(learner).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body)));
    }

    @Test
    void aFinishedSessionIsRecordedAndProvedByTheReviewsTheServerSaw() throws Exception {
        // Sans révision enregistrée : séance gardée mais non prouvée.
        record(Map.of("reviewedCards", 3, "durationMs", 45_000)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.verifiedCards").value(0))
                .andExpect(jsonPath("$.secondsPerCard").value(ReviewTiming.DEFAULT_SECONDS_PER_CARD));

        progress.save(new CourseProgress(userId, "python-basics", ProgressStatus.VALIDATED, Instant.now()));
        var due = json.readTree(mvc.perform(get("/api/reviews/due").cookie(learner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.secondsPerCard").value(25))
                .andExpect(jsonPath("$.secondsPerCardMeasured").value(false))
                .andReturn().getResponse().getContentAsString());
        for (int i = 0; i < 2; i++) {
            mvc.perform(post("/api/reviews/" + due.at("/cards/" + i + "/id").asText()).cookie(learner)
                    .contentType(MediaType.APPLICATION_JSON).content("{\"rating\":\"GOOD\"}"))
                    .andExpect(status().isOk());
        }
        record(Map.of("roadmapId", "ai-engineer", "reviewedCards", 2, "durationMs", 30_000))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.reviewedCards").value(2))
                .andExpect(jsonPath("$.verifiedCards").value(2))
                .andExpect(jsonPath("$.durationMs").value(30_000));
        assertThat(mongo.findAll(ReviewSession.class)).hasSize(2)
                .allSatisfy(s -> assertThat(s.userId()).isEqualTo(userId))
                .anySatisfy(s -> {
                    assertThat(s.roadmapId()).isEqualTo("ai-engineer");
                    assertThat(s.secondsPerCard()).isEqualTo(15.0);
                    assertThat(s.endedAt()).isAfter(s.startedAt());
                });
    }

    @Test
    void invalidMeasuresAreRefused() throws Exception {
        record(Map.of("reviewedCards", 0, "durationMs", 45_000)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.reviewedCards").exists());
        record(Map.of("reviewedCards", 3)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.durationMs").exists());
        record(Map.of("reviewedCards", 3, "durationMs", 5L * 3600 * 1000)).andExpect(status().isBadRequest());
        mvc.perform(post("/api/reviews/sessions").contentType(MediaType.APPLICATION_JSON)
                .content("{\"reviewedCards\":3,\"durationMs\":45000}")).andExpect(status().isUnauthorized());
        assertThat(mongo.findAll(ReviewSession.class)).isEmpty();
    }

    @Test
    void enoughMeasuredSessionsRecalibrateTheBudgetShownToLearnersAndToAdministrators() throws Exception {
        Instant now = Instant.now();
        for (int i = 0; i < ReviewTiming.MIN_SESSIONS; i++) {
            mongo.insert(new ReviewSession(null, "learner" + (i % ReviewTiming.MIN_LEARNERS), null, 20, 20 * 14_000L,
                    20, now.minusSeconds(3600), now.minusSeconds(3000)));
        }
        mongo.insert(new ReviewSession(null, "old", null, 20, 20 * 90_000L, 20, now.minusSeconds(40L * 86400),
                now.minusSeconds(40L * 86400))); // hors fenêtre
        mvc.perform(get("/api/reviews/due").cookie(learner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.secondsPerCard").value(14))
                .andExpect(jsonPath("$.secondsPerCardMeasured").value(true));

        mvc.perform(get("/api/admin/review-timing").cookie(learner)).andExpect(status().isForbidden());
        MvcResult owner = Accounts.register(mvc, mailer, "owner@example.com", "secret123456");
        mvc.perform(get("/api/admin/review-timing").cookie(Sessions.cookie(Sessions.token(owner))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.measured").value(true))
                .andExpect(jsonPath("$.sessions").value(ReviewTiming.MIN_SESSIONS))
                .andExpect(jsonPath("$.learners").value(ReviewTiming.MIN_LEARNERS))
                .andExpect(jsonPath("$.medianSecondsPerCard").value(14.0))
                .andExpect(jsonPath("$.targetSessions").value(ReviewTiming.MIN_SESSIONS))
                .andExpect(jsonPath("$.targetSessionsWithinTarget").value(ReviewTiming.MIN_SESSIONS));
    }
}
