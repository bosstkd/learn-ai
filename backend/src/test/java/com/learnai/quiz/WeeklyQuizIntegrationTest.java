package com.learnai.quiz;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.exam.ExamBank;
import com.learnai.exam.ExamDefinition;
import com.learnai.flashcard.FlashcardStateBackups;
import com.learnai.flashcard.Rating;
import com.learnai.flashcard.ReviewState;
import com.learnai.i18n.ContentLanguage;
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
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Story #48 : quiz de rappel hebdomadaire. 5 questions d'au moins 2 modules validés ; proposé par le tableau de bord
 * une fois par semaine (même quiz toute la semaine, nouveau la semaine suivante) ; un module sous 60 % voit ses
 * flashcards remises en révision, pas les autres.
 */
@SpringBootTest
@AutoConfigureMockMvc
class WeeklyQuizIntegrationTest {

    private static final List<String> PYTHON = List.of("python-basics", "python-data-structures",
            "python-oop-and-modules", "python-numpy-pandas");
    private static final List<String> MATHS = List.of("math-linear-algebra", "math-calculus", "math-probability",
            "math-statistics");
    private static final String UTC = "UTC";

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
    private ExamBank bank;
    @Autowired
    private MongoTemplate mongo;

    private String userId;
    private Cookie session;

    @BeforeEach
    void setUp() throws Exception {
        users.deleteAll();
        progress.deleteAll();
        mongo.remove(new Query(), WeeklyQuiz.COLLECTION);
        mongo.remove(new Query(), ReviewState.class);
        mongo.remove(new Query(), FlashcardStateBackups.COLLECTION);
        mongo.remove(new Query(), "learning_days");
        var registered = Accounts.register(mvc, mailer, "weekly-quiz@example.com", "secret123456");
        userId = json.readTree(registered.getResponse().getContentAsString()).at("/user/id").asText();
        session = Sessions.cookie(Sessions.token(registered));
    }

    private void validate(List<String> courses) {
        for (String c : courses) {
            progress.save(new CourseProgress(userId, c, ProgressStatus.VALIDATED, Instant.now()));
        }
    }

    private JsonNode read(MockHttpServletRequestBuilder request) throws Exception {
        return json.readTree(mvc.perform(request.cookie(session).header("X-Time-Zone", UTC))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private JsonNode dashboardQuiz() throws Exception {
        return read(get("/api/dashboard")).get("weeklyQuiz");
    }

    private JsonNode answer(String id, String answer) throws Exception {
        return read(post("/api/reviews/weekly-quiz/answers").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("questionId", id, "answer", answer))));
    }

    private ExamDefinition.Question question(String id) {
        String course = id.substring(0, id.indexOf(':'));
        String qid = id.substring(id.indexOf(':') + 1);
        return bank.find(course).orElseThrow().questions().stream().filter(q -> q.id().equals(qid)).findFirst()
                .orElseThrow();
    }

    private static String wrongAnswer(ExamDefinition.Question q) {
        if (q.isShortAnswer()) {
            return "certainly not the answer";
        }
        return q.options().stream().map(ExamDefinition.Option::id).filter(o -> !o.equals(q.correctOptionId()))
                .findFirst().orElseThrow();
    }

    private void storeState(String courseId, String cardId, Instant dueAt) {
        mongo.insert(new ReviewState(ReviewState.key(userId, cardId), userId, cardId, courseId, 3, 15, 2.6, dueAt,
                Instant.now().minus(2, ChronoUnit.DAYS), Rating.GOOD, 3, Instant.now().minus(30, ChronoUnit.DAYS)));
    }

    @Test
    void withFewerThanTwoValidatedModulesTheQuizIsLocked() throws Exception {
        validate(PYTHON);
        JsonNode status = dashboardQuiz();
        assertThat(status.get("state").asText()).isEqualTo("LOCKED");
        assertThat(status.get("validatedModules").asInt()).isEqualTo(1);
        assertThat(status.get("minModules").asInt()).isEqualTo(2);
        String body = mvc.perform(get("/api/reviews/weekly-quiz").cookie(session))
                .andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString();
        JsonNode error = json.readTree(body);
        assertThat(error.get("code").asText()).isEqualTo("WEEKLY_QUIZ_LOCKED");
        assertThat(error.at("/params/min").asInt()).isEqualTo(2);
        assertThat(mongo.count(new Query(), WeeklyQuiz.COLLECTION)).isZero();
    }

    @Test
    void fiveQuestionsFromTwoValidatedModulesProposedOnceAWeekByTheDashboard() throws Exception {
        validate(PYTHON);
        validate(MATHS);
        assertThat(dashboardQuiz().get("state").asText()).isEqualTo("AVAILABLE");

        JsonNode quiz = read(get("/api/reviews/weekly-quiz"));
        LocalDate monday = LocalDate.parse(quiz.get("weekStart").asText());
        assertThat(monday.getDayOfWeek()).isEqualTo(java.time.DayOfWeek.MONDAY);
        assertThat(quiz.get("nextWeekStart").asText()).isEqualTo(monday.plusWeeks(1).toString());
        assertThat(quiz.get("questions")).hasSize(5);
        Set<String> modules = new HashSet<>();
        Set<String> ids = new HashSet<>();
        quiz.get("questions").forEach(q -> {
            modules.add(q.get("stepId").asText());
            ids.add(q.get("id").asText());
            assertThat(q.get("correction").isNull()).isTrue();
            assertThat(PYTHON.contains(q.get("courseId").asText()) || MATHS.contains(q.get("courseId").asText()))
                    .isTrue();
        });
        assertThat(modules).containsExactlyInAnyOrder("python", "mathematics");
        assertThat(ids).hasSize(5);

        // même quiz toute la semaine (rien retiré), état sur le tableau de bord
        JsonNode again = read(get("/api/reviews/weekly-quiz"));
        assertThat(again.get("questions").toString()).isEqualTo(quiz.get("questions").toString());
        JsonNode status = dashboardQuiz();
        assertThat(status.get("state").asText()).isEqualTo("IN_PROGRESS");
        assertThat(status.get("answered").asInt()).isZero();
        assertThat(status.get("total").asInt()).isEqualTo(5);

        // les textes suivent la langue, les identifiants et l'ordre restent
        JsonNode fr = read(get("/api/reviews/weekly-quiz").header(ContentLanguage.HEADER, "fr"));
        for (int i = 0; i < 5; i++) {
            assertThat(fr.at("/questions/" + i + "/id").asText()).isEqualTo(quiz.at("/questions/" + i + "/id")
                    .asText());
        }

        // tout répondre juste : terminé, 100 %
        for (JsonNode q : quiz.get("questions")) {
            answer(q.get("id").asText(), question(q.get("id").asText()).expectedAnswer());
        }
        status = dashboardQuiz();
        assertThat(status.get("state").asText()).isEqualTo("COMPLETED");
        assertThat(status.get("scorePercent").asInt()).isEqualTo(100);
        assertThat(status.get("modulesToReview").asInt()).isZero();

        // semaine suivante (quiz de la semaine passée) : un nouveau quiz est proposé
        WeeklyQuiz current = mongo.findAll(WeeklyQuiz.class).get(0);
        String lastWeek = monday.minusWeeks(1).toString();
        mongo.remove(new Query(), WeeklyQuiz.COLLECTION);
        mongo.insert(new WeeklyQuiz(WeeklyQuiz.key(userId, current.roadmapId(), lastWeek), userId,
                current.roadmapId(), lastWeek, UTC, current.createdAt(), current.items(), current.answers(),
                current.completedAt(), current.modules()));
        assertThat(dashboardQuiz().get("state").asText()).isEqualTo("AVAILABLE");
        JsonNode next = read(get("/api/reviews/weekly-quiz"));
        assertThat(next.get("completed").asBoolean()).isFalse();
        assertThat(mongo.count(new Query(), WeeklyQuiz.COLLECTION)).isEqualTo(2);
    }

    @Test
    void aModuleScoredBelowSixtyPercentHasItsFlashcardsPutBackIntoReview() throws Exception {
        validate(PYTHON);
        validate(MATHS);
        Instant future = LocalDate.now(ZoneOffset.UTC).plusDays(20).atStartOfDay(ZoneOffset.UTC).toInstant();
        storeState(PYTHON.get(0), PYTHON.get(0) + ":card-a", future);
        storeState(PYTHON.get(1), PYTHON.get(1) + ":card-b", future);
        storeState(MATHS.get(0), MATHS.get(0) + ":card-c", future);
        int dueBefore = read(get("/api/dashboard")).get("flashcardsDue").asInt();

        JsonNode quiz = read(get("/api/reviews/weekly-quiz"));
        JsonNode last = null;
        int answered = 0;
        for (JsonNode q : quiz.get("questions")) {
            String id = q.get("id").asText();
            ExamDefinition.Question exam = question(id);
            boolean python = q.get("stepId").asText().equals("python");
            last = answer(id, python ? wrongAnswer(exam) : exam.expectedAnswer());
            answered++;
            assertThat(last.get("correct").asBoolean()).isEqualTo(!python);
            assertThat(last.get("completed").asBoolean()).isEqualTo(answered == 5);
        }
        JsonNode summary = last.get("summary");
        assertThat(summary.get("reviewThresholdPercent").asInt()).isEqualTo(60);
        assertThat(summary.get("total").asInt()).isEqualTo(5);
        for (JsonNode m : summary.get("modules")) {
            boolean python = m.get("stepId").asText().equals("python");
            assertThat(m.get("percent").asInt()).isEqualTo(python ? 0 : 100);
            assertThat(m.get("needsReview").asBoolean()).isEqualTo(python);
            assertThat(m.get("requeuedCards").asInt()).isEqualTo(python ? 2 : 0);
            assertThat(m.get("stepTitle").asText()).isNotBlank();
        }

        Instant now = Instant.now();
        for (String card : List.of(PYTHON.get(0) + ":card-a", PYTHON.get(1) + ":card-b")) {
            ReviewState s = mongo.findById(ReviewState.key(userId, card), ReviewState.class);
            assertThat(s.dueAt()).isBeforeOrEqualTo(now);
            assertThat(s.repetitions()).isZero();
            assertThat(s.intervalDays()).isZero();
            assertThat(s.reviews()).as("historique gardé").isEqualTo(3);
            assertThat(s.introducedAt()).as("pas une nouvelle carte").isNotNull();
            ReviewState backup = mongo.findById(s.id(), ReviewState.class, FlashcardStateBackups.COLLECTION);
            assertThat(backup.dueAt()).isEqualTo(s.dueAt());
        }
        ReviewState maths = mongo.findById(ReviewState.key(userId, MATHS.get(0) + ":card-c"), ReviewState.class);
        assertThat(maths.dueAt()).isEqualTo(future);
        assertThat(maths.repetitions()).isEqualTo(3);

        JsonNode dashboard = read(get("/api/dashboard"));
        assertThat(dashboard.get("flashcardsDue").asInt()).isGreaterThanOrEqualTo(Math.min(20, dueBefore + 2));
        assertThat(dashboard.at("/weeklyQuiz/modulesToReview").asInt()).isEqualTo(1);
        assertThat(dashboard.at("/weeklyQuiz/scorePercent").asInt()).isEqualTo(summary.get("scorePercent").asInt());

        // réponse renvoyée de nouveau : correction enregistrée, rien remis en révision une 2e fois
        String first = quiz.at("/questions/0/id").asText();
        JsonNode replay = answer(first, question(first).expectedAnswer());
        assertThat(replay.get("correct").asBoolean())
                .isEqualTo(!quiz.at("/questions/0/stepId").asText().equals("python"));
        assertThat(read(get("/api/reviews/weekly-quiz")).at("/questions/0/correction/givenAnswer").asText())
                .isEqualTo(replay.get("givenAnswer").asText());
        org.bson.Document day = mongo.getCollection("learning_days").find().first();
        assertThat(day.get("events", Number.class).intValue()).isEqualTo(5);
    }

    @Test
    void anUnknownQuestionOrAMissingQuizIsRefused() throws Exception {
        validate(PYTHON);
        validate(MATHS);
        mvc.perform(post("/api/reviews/weekly-quiz/answers").cookie(session).contentType(MediaType.APPLICATION_JSON)
                .content("{\"questionId\":\"python-basics:x\",\"answer\":\"a\"}")).andExpect(status().isConflict());
        read(get("/api/reviews/weekly-quiz"));
        String body = mvc.perform(post("/api/reviews/weekly-quiz/answers").cookie(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"questionId\":\"python-basics:not-drawn\",\"answer\":\"a\"}"))
                .andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString();
        assertThat(json.readTree(body).get("code").asText()).isEqualTo("REVIEW_QUIZ_QUESTION_NOT_FOUND");
        mvc.perform(post("/api/reviews/weekly-quiz/answers").cookie(session).contentType(MediaType.APPLICATION_JSON)
                .content("{}")).andExpect(status().isBadRequest());
    }
}
