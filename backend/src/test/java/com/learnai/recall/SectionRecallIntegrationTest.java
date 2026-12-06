package com.learnai.recall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.flashcard.FlashcardStateBackups;
import com.learnai.flashcard.NewCardQuota;
import com.learnai.flashcard.Rating;
import com.learnai.flashcard.ReviewState;
import com.learnai.flashcard.ReviewStateRepository;
import com.learnai.progress.CourseProgress;
import com.learnai.progress.CourseProgressRepository;
import com.learnai.roadmap.ProgressStatus;
import com.learnai.support.Accounts;
import com.learnai.support.InMemoryMongo;
import com.learnai.support.RecordingMailer;
import com.learnai.support.Sessions;
import com.learnai.user.UserRepository;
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

/** Story #56 : question de rappel de fin de section, correction immédiate, réponse enregistrée et reportée en SM-2. */
@SpringBootTest
@AutoConfigureMockMvc
class SectionRecallIntegrationTest {

    private static final String COURSE = "python-basics";
    private static final String URL = "/api/courses/" + COURSE + "/sections/";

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
    private SectionRecallAnswerRepository answers;

    @Autowired
    private MongoTemplate mongo;

    private String userId;
    private String token;

    @BeforeEach
    void setUp() throws Exception {
        users.deleteAll();
        progress.deleteAll();
        states.deleteAll();
        answers.deleteAll();
        mongo.remove(new Query(), FlashcardStateBackups.COLLECTION);
        mongo.remove(new Query(), NewCardQuota.Counter.class);
        MvcResult registered = Accounts.register(mvc, mailer, "recall@example.com", "secret123456");
        userId = json.readTree(registered.getResponse().getContentAsString()).at("/user/id").asText();
        token = Sessions.token(registered);
    }

    private JsonNode question(int section) throws Exception {
        MvcResult r = mvc.perform(get(URL + section + "/recall").cookie(Sessions.cookie(token)))
                .andExpect(status().isOk()).andReturn();
        return json.readTree(r.getResponse().getContentAsString());
    }

    private ResultActions answer(int section, String questionId, String answer) throws Exception {
        Map<String, String> body = new java.util.HashMap<>();
        body.put("questionId", questionId);
        body.put("answer", answer);
        return mvc.perform(post(URL + section + "/recall").cookie(Sessions.cookie(token))
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    @Test
    void asksAQuestionLinkedToTheSectionWithoutItsAnswer() throws Exception {
        JsonNode q = question(1);
        assertThat(q.get("courseId").asText()).isEqualTo(COURSE);
        assertThat(q.get("section").asInt()).isEqualTo(1);
        assertThat(q.get("sectionTitle").asText()).isNotBlank();
        assertThat(q.get("answeredBefore").asBoolean()).isFalse();
        assertThat(q.get("questionsInSection").asInt()).isEqualTo(2);
        // Première question de la section dans l'ordre de la banque, sans bonne réponse ni explication.
        assertThat(q.at("/question/id").asText()).isEqualTo("why");
        assertThat(q.at("/question/type").asText()).isEqualTo("CHOICE");
        assertThat(q.at("/question/options")).hasSize(4);
        assertThat(q.toString()).doesNotContain("correctOptionId").doesNotContain("explanation");
    }

    @Test
    void aWrongAnswerIsCorrectedImmediatelyRecordedAndScheduledForReview() throws Exception {
        answer(1, "why", "a").andExpect(status().isOk())
                .andExpect(jsonPath("$.correct").value(false))
                .andExpect(jsonPath("$.givenAnswer").value("a"))
                .andExpect(jsonPath("$.expectedAnswer").value("b"))
                .andExpect(jsonPath("$.expectedLabel").value("Its libraries, such as NumPy, pandas and PyTorch"))
                .andExpect(jsonPath("$.explanation").isNotEmpty())
                .andExpect(jsonPath("$.review.cardId").value(COURSE + ":why"))
                .andExpect(jsonPath("$.review.scheduled").value(true))
                .andExpect(jsonPath("$.review.rating").value("AGAIN"))
                .andExpect(jsonPath("$.review.intervalDays").value(1));

        assertThat(answers.findByUserIdAndCourseIdAndSection(userId, COURSE, 1))
                .singleElement().satisfies(a -> {
                    assertThat(a.questionId()).isEqualTo("why");
                    assertThat(a.correct()).isFalse();
                    assertThat(a.answer()).isEqualTo("a");
                });
        ReviewState state = states.findById(ReviewState.key(userId, COURSE + ":why")).orElseThrow();
        assertThat(state.lastRating()).isEqualTo(Rating.AGAIN);
        assertThat(state.repetitions()).isZero();
        assertThat(state.introducedAt()).as("does not use the daily cap of new flashcards").isNull();
    }

    @Test
    void theNextVisitAsksAnotherQuestionThenTheMissedOne() throws Exception {
        answer(1, "why", "a").andExpect(status().isOk());
        JsonNode next = question(1);
        assertThat(next.at("/question/id").asText()).isEqualTo("tf-curly-braces");
        assertThat(next.at("/question/type").asText()).isEqualTo("TRUE_FALSE");
        assertThat(next.get("answeredBefore").asBoolean()).isTrue();

        answer(1, "tf-curly-braces", "false").andExpect(status().isOk())
                .andExpect(jsonPath("$.correct").value(true))
                .andExpect(jsonPath("$.expectedLabel").value("False"))
                .andExpect(jsonPath("$.review.rating").value("GOOD"));
        // La question ratée revient avant la question réussie.
        assertThat(question(1).at("/question/id").asText()).isEqualTo("why");
    }

    @Test
    void aCorrectAnswerFeedsTheFlashcardOnceTheCourseIsValidated() throws Exception {
        answer(1, "why", "b").andExpect(status().isOk())
                .andExpect(jsonPath("$.correct").value(true))
                .andExpect(jsonPath("$.review.intervalDays").value(1));
        ReviewState state = states.findById(ReviewState.key(userId, COURSE + ":why")).orElseThrow();
        assertThat(state.repetitions()).isEqualTo(1);
        assertThat(state.dueAt()).isAfter(Instant.now());

        // Une 2e bonne réponse avant l'échéance ne change pas la programmation.
        answer(1, "why", "b").andExpect(status().isOk())
                .andExpect(jsonPath("$.review.scheduled").value(false));
        assertThat(states.findById(state.id()).orElseThrow().reviews()).isEqualTo(1);

        // Cours validé : la carte entre dans le paquet DÉJÀ programmée (pas nouvelle, pas due aujourd'hui).
        progress.save(new CourseProgress(userId, COURSE, ProgressStatus.VALIDATED, Instant.now()));
        JsonNode due = json.readTree(mvc.perform(get("/api/reviews/due").cookie(Sessions.cookie(token)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        due.get("cards").forEach(c -> assertThat(c.get("id").asText()).isNotEqualTo(COURSE + ":why"));
    }

    @Test
    void shortAnswersAreComparedLikeInTheExam() throws Exception {
        assertThat(question(3).at("/question/maxAnswerLength").isMissingNode()).isTrue(); // 1re question = choix
        answer(3, "continue", "  `Continue` ").andExpect(status().isOk())
                .andExpect(jsonPath("$.correct").value(true))
                .andExpect(jsonPath("$.expectedLabel").value("continue"));
    }

    @Test
    void invalidAnswersAreRefused() throws Exception {
        answer(1, "why", "").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid recall answer."))
                .andExpect(jsonPath("$.errors.answer").exists());
        answer(1, "why", "z").andExpect(status().isBadRequest());
        answer(1, null, "a").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.questionId").exists());
        answer(3, "continue", "x".repeat(201)).andExpect(status().isBadRequest());
        // Question d'une autre section (ou disparue de la banque) : 409.
        answer(2, "why", "b").andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("This recall question is no longer current, please reload it."));
        assertThat(answers.count()).isZero();
        assertThat(states.count()).isZero();
    }

    @Test
    void accessIsCheckedLikeTheCourse() throws Exception {
        mvc.perform(get(URL + "99/recall").cookie(Sessions.cookie(token))).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Section not found."));
        mvc.perform(get("/api/courses/unknown/sections/1/recall").cookie(Sessions.cookie(token)))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/courses/ml-fundamentals/sections/1/recall").cookie(Sessions.cookie(token)))
                .andExpect(status().isForbidden());
        mvc.perform(get(URL + "1/recall")).andExpect(status().isUnauthorized());
    }
}
