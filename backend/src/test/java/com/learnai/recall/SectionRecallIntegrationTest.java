package com.learnai.recall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.course.CourseReadingService;
import com.learnai.exam.ExamBank;
import com.learnai.exam.ExamDefinition;
import com.learnai.exam.ExamDefinition.Question;
import com.learnai.exam.RecallBank;
import com.learnai.flashcard.Flashcard;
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

/**
 * Story #56 : question de rappel de fin de section, correction immédiate, réponse enregistrée et reportée en SM-2.
 * Story #110 : questions de la banque de RAPPEL (séparée de l'examen), options mélangées.
 */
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

    @Autowired
    private CourseReadingService readings;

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

    @Autowired
    private RecallBank recallBank;

    @Autowired
    private ExamBank examBank;

    /** Questions de rappel de la section 1 du cours (banque livrée) : un choix puis un vrai/faux. */
    private Question first(int section) {
        return recallBank.questionsOfSection(COURSE, section).get(0);
    }

    private Question second(int section) {
        return recallBank.questionsOfSection(COURSE, section).get(1);
    }

    private static String wrongOption(Question q) {
        return q.options().stream().map(ExamDefinition.Option::id).filter(id -> !id.equals(q.correctOptionId()))
                .findFirst().orElseThrow();
    }

    private static String label(Question q) {
        return q.options().stream().filter(o -> o.id().equals(q.correctOptionId())).findFirst().orElseThrow().label();
    }

    @Test
    void asksAQuestionLinkedToTheSectionWithoutItsAnswer() throws Exception {
        JsonNode q = question(1);
        assertThat(q.get("courseId").asText()).isEqualTo(COURSE);
        assertThat(q.get("section").asInt()).isEqualTo(1);
        assertThat(q.get("sectionTitle").asText()).isNotBlank();
        assertThat(q.get("answeredBefore").asBoolean()).isFalse();
        assertThat(q.get("questionsInSection").asInt()).isEqualTo(recallBank.questionsOfSection(COURSE, 1).size())
                .isGreaterThanOrEqualTo(2);
        // Première question de rappel de la section dans l'ordre de la banque, sans bonne réponse ni explication.
        assertThat(q.at("/question/id").asText()).isEqualTo(first(1).id());
        assertThat(q.at("/question/type").asText()).isEqualTo("CHOICE");
        assertThat(q.at("/question/options")).hasSize(first(1).options().size());
        assertThat(q.toString()).doesNotContain("correctOptionId").doesNotContain("explanation");
    }

    /** Story #110 : le rappel ne montre JAMAIS une question de l'examen (banque séparée). */
    @Test
    void recallQuestionsAreNeverExamQuestions() throws Exception {
        java.util.Set<String> examPrompts = new java.util.HashSet<>();
        examBank.find(COURSE).orElseThrow().questions().forEach(q -> examPrompts.add(q.prompt()));
        int sections = readings.sectionTitles(COURSE).size();
        for (int section = 1; section <= sections; section++) {
            for (int visit = 0; visit < recallBank.questionsOfSection(COURSE, section).size(); visit++) {
                JsonNode q = question(section);
                assertThat(examPrompts).doesNotContain(q.at("/question/prompt").asText());
                answer(section, q.at("/question/id").asText(), q.at("/question/options/0/id").asText())
                        .andExpect(status().isOk());
            }
        }
        // Une question d'examen rattachée à une section est refusée comme une question inconnue.
        Question exam = examBank.find(COURSE).orElseThrow().questions().stream()
                .filter(q -> q.section() != null && !q.isShortAnswer()).findFirst().orElseThrow();
        answer(exam.section(), exam.id(), exam.correctOptionId()).andExpect(status().isConflict());
    }

    /** Story #110 : options mélangées à chaque présentation, comme à l'examen. */
    @Test
    void theOptionsAreShuffledAtEachPresentation() throws Exception {
        java.util.Set<String> orders = new java.util.HashSet<>();
        for (int i = 0; i < 20; i++) {
            JsonNode q = question(1);
            assertThat(q.at("/question/id").asText()).isEqualTo(first(1).id()); // jamais répondue : même question
            StringBuilder order = new StringBuilder();
            q.at("/question/options").forEach(o -> order.append(o.get("id").asText()));
            orders.add(order.toString());
            java.util.List<String> labels = new java.util.ArrayList<>();
            q.at("/question/options").forEach(o -> labels.add(o.get("label").asText()));
            assertThat(labels).containsExactlyInAnyOrderElementsOf(first(1).options().stream().map(ExamDefinition.Option::label).toList());
        }
        assertThat(orders).as("the bank order is not always shown").hasSizeGreaterThan(1);
    }

    @Test
    void aWrongAnswerIsCorrectedImmediatelyRecordedAndScheduledForReview() throws Exception {
        Question q = first(1);
        String card = Flashcard.recallIdOf(COURSE, q.id());
        String wrong = wrongOption(q);
        answer(1, q.id(), wrong).andExpect(status().isOk())
                .andExpect(jsonPath("$.correct").value(false))
                .andExpect(jsonPath("$.givenAnswer").value(wrong))
                .andExpect(jsonPath("$.expectedAnswer").value(q.correctOptionId()))
                .andExpect(jsonPath("$.expectedLabel").value(label(q)))
                .andExpect(jsonPath("$.explanation").value(q.explanation()))
                .andExpect(jsonPath("$.review.cardId").value(card))
                .andExpect(jsonPath("$.review.scheduled").value(true))
                .andExpect(jsonPath("$.review.rating").value("AGAIN"))
                .andExpect(jsonPath("$.review.intervalDays").value(1));

        assertThat(answers.findByUserIdAndCourseIdAndSection(userId, COURSE, 1))
                .singleElement().satisfies(a -> {
                    assertThat(a.questionId()).isEqualTo(q.id());
                    assertThat(a.correct()).isFalse();
                    assertThat(a.answer()).isEqualTo(wrong);
                });
        ReviewState state = states.findById(ReviewState.key(userId, card)).orElseThrow();
        assertThat(state.lastRating()).isEqualTo(Rating.AGAIN);
        assertThat(state.repetitions()).isZero();
        assertThat(state.introducedAt()).as("does not use the daily cap of new flashcards").isNull();
    }

    @Test
    void theNextVisitAsksAnotherQuestionThenTheMissedOne() throws Exception {
        answer(1, first(1).id(), wrongOption(first(1))).andExpect(status().isOk());
        JsonNode next = question(1);
        Question tf = second(1);
        assertThat(next.at("/question/id").asText()).isEqualTo(tf.id());
        assertThat(next.at("/question/type").asText()).isEqualTo("TRUE_FALSE");
        assertThat(next.get("answeredBefore").asBoolean()).isTrue();

        answer(1, tf.id(), tf.correctOptionId()).andExpect(status().isOk())
                .andExpect(jsonPath("$.correct").value(true))
                .andExpect(jsonPath("$.expectedLabel").value(label(tf)))
                .andExpect(jsonPath("$.review.rating").value("GOOD"));
        // La question ratée revient avant la question réussie.
        assertThat(question(1).at("/question/id").asText()).isEqualTo(first(1).id());
    }

    @Test
    void aCorrectAnswerFeedsTheFlashcardOnceTheCourseIsValidated() throws Exception {
        Question q = first(1);
        String card = Flashcard.recallIdOf(COURSE, q.id());
        answer(1, q.id(), q.correctOptionId()).andExpect(status().isOk())
                .andExpect(jsonPath("$.correct").value(true))
                .andExpect(jsonPath("$.review.intervalDays").value(1));
        ReviewState state = states.findById(ReviewState.key(userId, card)).orElseThrow();
        assertThat(state.repetitions()).isEqualTo(1);
        assertThat(state.dueAt()).isAfter(Instant.now());

        // Une 2e bonne réponse avant l'échéance ne change pas la programmation.
        answer(1, q.id(), q.correctOptionId()).andExpect(status().isOk())
                .andExpect(jsonPath("$.review.scheduled").value(false));
        assertThat(states.findById(state.id()).orElseThrow().reviews()).isEqualTo(1);

        // Cours validé : la carte de rappel entre dans le paquet DÉJÀ programmée (pas nouvelle, pas due aujourd'hui).
        progress.save(new CourseProgress(userId, COURSE, ProgressStatus.VALIDATED, Instant.now()));
        JsonNode due = json.readTree(mvc.perform(get("/api/reviews/due").cookie(Sessions.cookie(token)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        java.util.List<String> ids = new java.util.ArrayList<>();
        due.get("cards").forEach(c -> ids.add(c.get("id").asText()));
        assertThat(ids).doesNotContain(card)
                .as("the other recall cards of the course are in the deck").contains(Flashcard.recallIdOf(COURSE, second(1).id()));
    }

    @Test
    void invalidAnswersAreRefused() throws Exception {
        Question q = first(1);
        answer(1, q.id(), "").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid recall answer."))
                .andExpect(jsonPath("$.errors.answer").exists());
        answer(1, q.id(), "z").andExpect(status().isBadRequest());
        answer(1, null, "a").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.questionId").exists());
        // Question d'une autre section (ou disparue de la banque) : 409.
        answer(2, q.id(), q.correctOptionId()).andExpect(status().isConflict())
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
