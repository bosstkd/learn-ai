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
        mongo.remove(new Query(), ReviewSessionStart.class);
        mongo.remove(Query.query(org.springframework.data.mongodb.core.query.Criteria.where("_id")
                .is(ReviewTimingThresholdsSetting.ID)), ReviewTimingThresholdsSetting.class);
        sessions.clearCache();
        MvcResult registered = Accounts.register(mvc, mailer, "timing@example.com", "secret123456");
        userId = json.readTree(registered.getResponse().getContentAsString()).at("/user/id").asText();
        learner = Sessions.cookie(Sessions.token(registered));
    }

    private ResultActions record(Object body) throws Exception {
        return mvc.perform(post("/api/reviews/sessions").cookie(learner).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body)));
    }

    /** Story #126 : la séance est ouverte par le serveur avec le paquet du jour ({@code sessionId}). */
    private com.fasterxml.jackson.databind.JsonNode due(String query) throws Exception {
        return json.readTree(mvc.perform(get("/api/reviews/due" + query).cookie(learner)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    private void rate(String cardId) throws Exception {
        mvc.perform(post("/api/reviews/" + cardId).cookie(learner)
                .contentType(MediaType.APPLICATION_JSON).content("{\"rating\":\"GOOD\"}"))
                .andExpect(status().isOk());
    }

    /**
     * Story #126 : la durée et le nombre de notes sont MESURÉS PAR LE SERVEUR (démarrage -> dernière note
     * enregistrée) ; ce que déclare le navigateur est ignoré.
     */
    @Test
    void aFinishedSessionIsMeasuredByTheServerFromItsStartToItsLastRecordedRating() throws Exception {
        // Aucun cours validé : paquet vide, pas de séance ouverte.
        assertThat(due("").get("sessionId").isNull()).isTrue();
        assertThat(mongo.findAll(ReviewSessionStart.class)).isEmpty();

        progress.save(new CourseProgress(userId, "python-basics", ProgressStatus.VALIDATED, Instant.now()));
        // Séance sans note : rien d'enregistré, mais consommée.
        String empty = due("").get("sessionId").asText();
        record(Map.of("sessionId", empty)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.reviewedCards").value(0))
                .andExpect(jsonPath("$.secondsPerCard").value(ReviewTiming.DEFAULT_SECONDS_PER_CARD));
        record(Map.of("sessionId", empty)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("REVIEW_SESSION_NOT_FOUND"));

        var cards = due("");
        assertThat(cards.get("secondsPerCard").asInt()).isEqualTo(25);
        assertThat(cards.get("secondsPerCardMeasured").asBoolean()).isFalse();
        rate(cards.at("/cards/0/id").asText()); // AVANT la séance mesurée : non comptée
        var session = due("?roadmapId=ai-engineer");
        String id = session.get("sessionId").asText();
        // Démarrage vieilli de 30 s (horloge réelle des tests).
        mongo.updateFirst(Query.query(org.springframework.data.mongodb.core.query.Criteria.where("_id").is(id)),
                new org.springframework.data.mongodb.core.query.Update()
                        .set("startedAt", Instant.now().minusSeconds(30)), ReviewSessionStart.class);
        for (int i = 0; i < 2; i++) {
            rate(session.at("/cards/" + i + "/id").asText());
        }
        // Le navigateur déclare 1000 cartes et 1 s : ignoré.
        record(Map.of("sessionId", id, "reviewedCards", 1000, "durationMs", 1000)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.reviewedCards").value(2))
                .andExpect(jsonPath("$.verifiedCards").value(2));
        assertThat(mongo.findAll(ReviewSession.class)).singleElement().satisfies(saved -> {
            assertThat(saved.userId()).isEqualTo(userId);
            assertThat(saved.roadmapId()).isEqualTo("ai-engineer");
            assertThat(saved.reviewedCards()).isEqualTo(2);
            assertThat(saved.durationMs()).isBetween(29_000L, 60_000L);
            assertThat(saved.endedAt()).isAfter(saved.startedAt());
        });
        // Consommée : une seule fois.
        record(Map.of("sessionId", id)).andExpect(status().isNotFound());
    }

    @Test
    void aSessionCanOnlyBeRecordedByItsLearnerBeforeItExpires() throws Exception {
        progress.save(new CourseProgress(userId, "python-basics", ProgressStatus.VALIDATED, Instant.now()));
        String id = due("").get("sessionId").asText();
        MvcResult other = Accounts.register(mvc, mailer, "other@example.com", "secret123456");
        mvc.perform(post("/api/reviews/sessions").cookie(Sessions.cookie(Sessions.token(other)))
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("sessionId", id))))
                .andExpect(status().isNotFound());
        // Expirée (REVIEW_SESSION_MAX_DURATION dépassée) : refusée.
        mongo.updateFirst(Query.query(org.springframework.data.mongodb.core.query.Criteria.where("_id").is(id)),
                new org.springframework.data.mongodb.core.query.Update()
                        .set("expiresAt", Instant.now().minusSeconds(1)), ReviewSessionStart.class);
        record(Map.of("sessionId", id)).andExpect(status().isNotFound());
    }

    @Test
    void invalidRequestsAreRefused() throws Exception {
        record(Map.of()).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.sessionId").exists());
        record(Map.of("sessionId", "x".repeat(65))).andExpect(status().isBadRequest());
        record(Map.of("sessionId", "unknown")).andExpect(status().isNotFound());
        mvc.perform(post("/api/reviews/sessions").contentType(MediaType.APPLICATION_JSON)
                .content("{\"sessionId\":\"abc\"}")).andExpect(status().isUnauthorized());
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
                .andExpect(jsonPath("$.targetSessionsWithinTarget").value(ReviewTiming.MIN_SESSIONS))
                // Story #126 : seuils appliqués et plafond suggéré par les données, pour les revoir.
                .andExpect(jsonPath("$.thresholds.minSessions").value(ReviewTiming.MIN_SESSIONS))
                .andExpect(jsonPath("$.thresholds.minLearners").value(ReviewTiming.MIN_LEARNERS))
                .andExpect(jsonPath("$.thresholds.maxSecondsPerCard").value(ReviewTiming.MAX_SECONDS_PER_CARD))
                .andExpect(jsonPath("$.suggestedMaxSecondsPerCard").value(14.0));
    }

    /**
     * Story #138 : les seuils (20 séances, 5 apprenants, 300 s par carte) ne restent pas figés : un administrateur
     * les confronte aux mesures et les fixe en ligne ; la révision est appliquée tout de suite (budget montré aux
     * apprenants compris), tracée (qui, quand, mesures du moment), et peut être retirée.
     */
    @Test
    void anAdministratorReviewsTheThresholdsAgainstTheMeasures() throws Exception {
        Instant now = Instant.now();
        for (int i = 0; i < 6; i++) { // 6 séances de 3 apprenants : trop peu pour les seuils par défaut
            mongo.insert(new ReviewSession(null, "learner" + (i % 3), null, 20, 20 * 12_000L, 20,
                    now.minusSeconds(3600), now.minusSeconds(3000)));
        }
        mongo.insert(new ReviewSession(null, "slow", null, 20, 20 * 200_000L, 20, now.minusSeconds(3600),
                now.minusSeconds(3000))); // 200 s par carte : sous le plafond configuré (300 s)
        Cookie owner = Sessions.cookie(Sessions.token(Accounts.register(mvc, mailer, "owner@example.com",
                "secret123456")));
        mvc.perform(get("/api/admin/review-timing").cookie(owner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.measured").value(false))
                .andExpect(jsonPath("$.thresholdsReview").doesNotExist())
                .andExpect(jsonPath("$.configuredThresholds.minSessions").value(ReviewTiming.MIN_SESSIONS));

        String revised = "{\"minSessions\":6,\"minLearners\":3,\"maxSecondsPerCard\":120}";
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .put("/api/admin/review-timing/thresholds").cookie(learner)
                        .contentType(MediaType.APPLICATION_JSON).content(revised))
                .andExpect(status().isForbidden());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .put("/api/admin/review-timing/thresholds").cookie(owner)
                        .contentType(MediaType.APPLICATION_JSON).content(revised))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.measured").value(true))
                .andExpect(jsonPath("$.sessions").value(6))
                .andExpect(jsonPath("$.ignoredSessions").value(1))
                .andExpect(jsonPath("$.secondsPerCard").value(12))
                .andExpect(jsonPath("$.thresholds.maxSecondsPerCard").value(120))
                .andExpect(jsonPath("$.configuredThresholds.maxSecondsPerCard").value(ReviewTiming.MAX_SECONDS_PER_CARD))
                .andExpect(jsonPath("$.thresholdsReview.reviewedBy").value("owner@example.com"))
                .andExpect(jsonPath("$.thresholdsReview.reviewedAt").exists())
                .andExpect(jsonPath("$.thresholdsReview.sessionsAtReview").value(6))
                .andExpect(jsonPath("$.thresholdsReview.learnersAtReview").value(3));
        // Appliqué aux apprenants sans attendre le cache.
        mvc.perform(get("/api/reviews/due").cookie(learner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.secondsPerCard").value(12))
                .andExpect(jsonPath("$.secondsPerCardMeasured").value(true));
        // Relu depuis la base par une autre instance (cache vide).
        sessions.clearCache();
        assertThat(sessions.calibration().thresholds()).isEqualTo(new ReviewTiming.Thresholds(6, 3, 120));
        assertThat(sessions.configuredThresholds()).isEqualTo(ReviewTiming.Thresholds.DEFAULT);

        // Valeurs refusées, champ par champ ; rien de changé.
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .put("/api/admin/review-timing/thresholds").cookie(owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"minSessions\":0,\"minLearners\":3,\"maxSecondsPerCard\":4000}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.minSessions").exists())
                .andExpect(jsonPath("$.errors.maxSecondsPerCard").exists())
                .andExpect(jsonPath("$.fieldCodes.minSessions").exists());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .put("/api/admin/review-timing/thresholds").cookie(owner)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.minLearners").exists());
        assertThat(sessions.calibration().thresholds().maxSecondsPerCard()).isEqualTo(120);

        // Retour à la configuration.
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .delete("/api/admin/review-timing/thresholds").cookie(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.measured").value(false))
                .andExpect(jsonPath("$.thresholdsReview").doesNotExist())
                .andExpect(jsonPath("$.thresholds.minSessions").value(ReviewTiming.MIN_SESSIONS));
        assertThat(mongo.findById(ReviewTimingThresholdsSetting.ID, ReviewTimingThresholdsSetting.class)).isNull();
    }
}
