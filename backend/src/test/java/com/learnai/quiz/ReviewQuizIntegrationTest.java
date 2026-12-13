package com.learnai.quiz;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.exam.ExamBank;
import com.learnai.exam.ExamAttempt;
import com.learnai.exam.ExamDefinition;
import com.learnai.i18n.ContentLanguage;
import com.learnai.progress.CourseProgress;
import com.learnai.progress.CourseProgressRepository;
import com.learnai.roadmap.ProgressStatus;
import com.learnai.support.Accounts;
import com.learnai.support.RecordingMailer;
import com.learnai.support.Sessions;
import com.learnai.support.SharedContextIntegrationTest;
import com.learnai.user.UserRepository;
import jakarta.servlet.http.Cookie;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Story #140 : quiz de révision mixte. Questions des cours VALIDÉS seulement, alternées, dans la langue résolue avec
 * le MÊME identifiant en FR et en EN ; correction identique dans les deux langues ; relecture des textes sans
 * écriture ; 404 sans cours validé ou pour la question d'un cours non validé ; 400 réponse invalide.
 */
class ReviewQuizIntegrationTest extends SharedContextIntegrationTest {

    private static final String OOP = "python-oop-and-modules";
    private static final String DATA = "python-data-structures";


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
        mongo.remove(new Query(), "learning_days");
        mongo.remove(new Query(), ReviewQuizScores.COLLECTION);
        var registered = Accounts.register(mvc, mailer, "mixed-quiz@example.com", "secret123456");
        userId = json.readTree(registered.getResponse().getContentAsString()).at("/user/id").asText();
        session = Sessions.cookie(Sessions.token(registered));
    }

    private void validate(String... courses) {
        for (String c : courses) {
            progress.save(new CourseProgress(userId, c, ProgressStatus.VALIDATED, Instant.now()));
        }
    }

    private JsonNode read(MockHttpServletRequestBuilder request) throws Exception {
        return json.readTree(mvc.perform(request.cookie(session)).andExpect(status().isOk()).andReturn()
                .getResponse().getContentAsString());
    }

    private JsonNode answer(String questionId, String answer, String language) throws Exception {
        return read(post("/api/reviews/quiz/answers").header(ContentLanguage.HEADER, language)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("questionId", questionId, "answer", answer))));
    }

    @Test
    void withoutAValidatedCourseThereIsNoQuiz() throws Exception {
        String body = mvc.perform(get("/api/reviews/quiz").cookie(session)).andExpect(status().isNotFound())
                .andReturn().getResponse().getContentAsString();
        assertThat(json.readTree(body).get("code").asText()).isEqualTo("REVIEW_QUIZ_EMPTY");
    }

    @Test
    void storySixtyFiveOneValidatedCourseIsNotEnoughForTheMixedQuiz() throws Exception {
        validate(OOP);
        String body = mvc.perform(get("/api/reviews/quiz").cookie(session)).andExpect(status().isNotFound())
                .andReturn().getResponse().getContentAsString();
        JsonNode error = json.readTree(body);
        assertThat(error.get("code").asText()).isEqualTo("REVIEW_QUIZ_EMPTY");
        assertThat(error.at("/params/min").asInt()).isEqualTo(ReviewQuizPlan.MIN_VALIDATED_COURSES);
    }

    @Test
    void storySixtyFiveTenQuestionsFavourTheWeakestCourseAndNothingIsValidatedOrChanged() throws Exception {
        validate(OOP, DATA);
        mongo.insert(new ExamAttempt(null, userId, OOP, Instant.now(), 2, 5, 40, false, List.of()));
        mongo.insert(new ExamAttempt(null, userId, OOP, Instant.now(), 4, 5, 80, true, List.of()));
        mongo.insert(new ExamAttempt(null, userId, DATA, Instant.now(), 5, 5, 100, true, List.of()));
        Query mine = new Query(org.springframework.data.mongodb.core.query.Criteria.where("userId").is(userId));
        long attemptsBefore = mongo.count(mine, ExamAttempt.class);
        List<CourseProgress> progressBefore = progress.findAll();

        JsonNode quiz = read(get("/api/reviews/quiz"));
        assertThat(quiz.get("questions")).hasSize(ReviewQuizService.DEFAULT_QUESTIONS);
        assertThat(quiz.get("minValidatedCourses").asInt()).isEqualTo(2);
        assertThat(quiz.get("reviewThresholdPercent").asInt()).isEqualTo(ReviewQuizPlan.REVIEW_THRESHOLD_PERCENT);
        Map<String, Integer> perCourse = new java.util.HashMap<>();
        quiz.get("questions").forEach(q -> perCourse.merge(q.get("courseId").asText(), 1, Integer::sum));
        // moyenne OOP 60 (poids 50) contre DATA 100 (poids 10) : 8 questions pour OOP, 2 pour DATA
        assertThat(perCourse).containsEntry(OOP, 8).containsEntry(DATA, 2);
        Map<String, JsonNode> themes = new java.util.HashMap<>();
        quiz.get("courses").forEach(t -> themes.put(t.get("courseId").asText(), t));
        assertThat(themes.get(OOP).get("examScorePercent").asInt()).isEqualTo(60);
        assertThat(themes.get(OOP).get("questions").asInt()).isEqualTo(8);
        assertThat(themes.get(DATA).get("examScorePercent").asInt()).isEqualTo(100);
        assertThat(themes.get(DATA).get("courseTitle").asText()).isNotBlank();

        // répondre faux partout : aucune tentative d'examen, aucun statut de cours modifié
        for (JsonNode q : quiz.get("questions")) {
            JsonNode question = q.get("question");
            String given = "SHORT_ANSWER".equals(question.get("type").asText()) ? "definitely wrong"
                    : question.get("options").get(0).get("id").asText();
            answer(q.get("id").asText(), given, "en");
        }
        assertThat(mongo.count(mine, ExamAttempt.class)).isEqualTo(attemptsBefore);
        assertThat(progress.findAll()).usingRecursiveFieldByFieldElementComparator()
                .containsExactlyInAnyOrderElementsOf(progressBefore);
        mongo.remove(mine, ExamAttempt.class);
    }

    @Test
    void questionsOfEveryValidatedCourseAlternateAndAreServedInTheDisplayedLanguage() throws Exception {
        validate(OOP, DATA);
        JsonNode en = read(get("/api/reviews/quiz").param("count", "6").header(ContentLanguage.HEADER, "en"));
        assertThat(en.get("countsTowardsExam").asBoolean()).isFalse();
        assertThat(en.get("validatedCourses").asInt()).isEqualTo(2);
        List<String> courses = new ArrayList<>();
        List<String> ids = new ArrayList<>();
        en.get("questions").forEach(q -> {
            courses.add(q.get("courseId").asText());
            ids.add(q.get("id").asText());
            assertThat(q.get("id").asText()).isEqualTo(q.get("courseId").asText() + ":"
                    + q.at("/question/id").asText());
        });
        assertThat(courses).hasSize(6);
        for (int i = 1; i < courses.size(); i++) {
            assertThat(courses.get(i)).as("alternance").isNotEqualTo(courses.get(i - 1));
        }
        assertThat(new HashSet<>(ids)).hasSize(6);

        // mêmes questions relues en français : mêmes identifiants, options (ids) dans le même ordre, textes traduits
        JsonNode fr = read(get("/api/reviews/quiz/questions").param("ids", String.join(",", ids))
                .header(ContentLanguage.HEADER, "fr"));
        assertThat(fr.at("/localization/language").asText()).isEqualTo("fr");
        assertThat(fr.get("questions")).hasSize(6);
        int translated = 0;
        for (int i = 0; i < 6; i++) {
            JsonNode f = fr.get("questions").get(i);
            assertThat(f.get("id").asText()).isEqualTo(ids.get(i));
            String id = ids.get(i).substring(ids.get(i).indexOf(':') + 1);
            JsonNode e = en.get("questions").get(i);
            if (!f.at("/question/prompt").asText().equals(e.at("/question/prompt").asText())) {
                translated++;
            }
            assertThat(f.at("/question/type").asText()).isEqualTo(e.at("/question/type").asText());
            assertThat(id).isNotBlank();
        }
        assertThat(translated).as("les deux cours ont leur examen en français").isEqualTo(6);
        assertThat(fr.at("/localization/fallbackFields").toString()).doesNotContain("question:");
    }

    @Test
    void theGradingIsTheSameInBothLanguagesAndOnlyTheTextsChange() throws Exception {
        validate(OOP);
        ExamDefinition.Question q = bank.find(OOP).orElseThrow().questions().stream()
                .filter(x -> !x.isShortAnswer()).findFirst().orElseThrow();
        String id = OOP + ":" + q.id();
        String wrong = q.options().stream().map(ExamDefinition.Option::id)
                .filter(o -> !o.equals(q.correctOptionId())).findFirst().orElseThrow();
        JsonNode rightEn = answer(id, q.correctOptionId(), "en");
        JsonNode rightFr = answer(id, q.correctOptionId(), "fr");
        JsonNode wrongFr = answer(id, wrong, "fr");
        assertThat(rightEn.get("correct").asBoolean()).isTrue();
        assertThat(rightFr.get("correct").asBoolean()).isTrue();
        assertThat(wrongFr.get("correct").asBoolean()).isFalse();
        assertThat(rightFr.get("expectedAnswer").asText()).isEqualTo(rightEn.get("expectedAnswer").asText());
        assertThat(rightFr.get("explanation").asText()).isNotEqualTo(rightEn.get("explanation").asText());
        assertThat(rightEn.get("section").asInt()).isEqualTo(q.section());
        // jour d'apprentissage compté (3 réponses), pas la correction relue dans l'autre langue
        org.bson.Document day = mongo.getCollection("learning_days").find().first();
        assertThat(day).isNotNull();
        assertThat(day.get("events", Number.class).intValue()).isEqualTo(3);
        JsonNode reread = read(post("/api/reviews/quiz/answers").header(ContentLanguage.HEADER, "en")
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("questionId", id,
                        "answer", wrong, "reread", true))));
        assertThat(reread.get("correct").asBoolean()).isFalse();
        assertThat(reread.get("explanation").asText()).isEqualTo(rightEn.get("explanation").asText());
        assertThat(mongo.getCollection("learning_days").find().first().get("events", Number.class).intValue())
                .isEqualTo(3);

        // réponse courte acceptée dans l'autre langue
        ExamDefinition.Question shortAnswer = bank.find(OOP).orElseThrow().questions().stream()
                .filter(ExamDefinition.Question::isShortAnswer).findFirst().orElseThrow();
        String accepted = shortAnswer.acceptedAnswers().get(0);
        assertThat(answer(OOP + ":" + shortAnswer.id(), accepted, "fr").get("correct").asBoolean()).isTrue();
    }

    @Test
    void aQuestionOfACourseNotValidatedOrABadAnswerIsRefused() throws Exception {
        validate(OOP);
        ExamDefinition.Question other = bank.find(DATA).orElseThrow().questions().get(0);
        String body = mvc.perform(post("/api/reviews/quiz/answers").cookie(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("questionId", DATA + ":" + other.id(),
                                "answer", other.expectedAnswer()))))
                .andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString();
        assertThat(json.readTree(body).get("code").asText()).isEqualTo("REVIEW_QUIZ_QUESTION_NOT_FOUND");
        // textes : la question d'un cours non validé n'est pas renvoyée
        assertThat(read(get("/api/reviews/quiz/questions").param("ids", DATA + ":" + other.id()))
                .get("questions")).isEmpty();

        ExamDefinition.Question mine = bank.find(OOP).orElseThrow().questions().stream()
                .filter(x -> !x.isShortAnswer()).findFirst().orElseThrow();
        String invalid = mvc.perform(post("/api/reviews/quiz/answers").cookie(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("questionId", OOP + ":" + mine.id(),
                                "answer", "not-an-option"))))
                .andExpect(status().isBadRequest()).andReturn().getResponse().getContentAsString();
        assertThat(json.readTree(invalid).at("/fieldCodes/answer").asText()).isEqualTo("RECALL_ANSWER_REQUIRED");
        mvc.perform(post("/api/reviews/quiz/answers").cookie(session).contentType(MediaType.APPLICATION_JSON)
                .content("{}")).andExpect(status().isBadRequest());
    }

    private void answerTimes(String course, boolean right, int times, boolean reread) throws Exception {
        ExamDefinition.Question q = bank.find(course).orElseThrow().questions().stream()
                .filter(x -> !x.isShortAnswer()).findFirst().orElseThrow();
        String given = right ? q.correctOptionId()
                : q.options().stream().map(ExamDefinition.Option::id).filter(o -> !o.equals(q.correctOptionId()))
                        .findFirst().orElseThrow();
        for (int i = 0; i < times; i++) {
            Map<String, Object> body = new java.util.HashMap<>(Map.of("questionId", course + ":" + q.id(),
                    "answer", given));
            if (reread) {
                body.put("reread", true);
            }
            read(post("/api/reviews/quiz/answers").contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsString(body)));
        }
    }

    @Test
    void storyOneSixtyThreeTheMinimumOfCoursesIsSentByTheRoadmapItself() throws Exception {
        JsonNode roadmap = read(get("/api/roadmap"));
        assertThat(roadmap.get("reviewQuizMinCourses").asInt()).isEqualTo(ReviewQuizPlan.MIN_VALIDATED_COURSES);
    }

    @Test
    void storyOneSixtyThreeQuizAnswersAreStoredAndWeighTheNextDraw() throws Exception {
        validate(OOP, DATA);
        // sans tentative d'examen, les deux cours partent à égalité (score par défaut)
        answerTimes(DATA, false, ReviewQuizScores.RECENT_ANSWERS + 2, false);
        answerTimes(OOP, true, ReviewQuizScores.RECENT_ANSWERS, false);
        // une correction relue (changement de langue) n'est pas une nouvelle réponse
        answerTimes(OOP, false, 3, true);

        ReviewQuizScore data = mongo.findById(ReviewQuizScore.key(userId, DATA), ReviewQuizScore.class);
        assertThat(data).isNotNull();
        assertThat(data.answered()).isEqualTo(ReviewQuizScores.RECENT_ANSWERS);
        assertThat(data.correct()).isZero();
        ReviewQuizScore oop = mongo.findById(ReviewQuizScore.key(userId, OOP), ReviewQuizScore.class);
        assertThat(oop.answered()).isEqualTo(ReviewQuizScores.RECENT_ANSWERS);
        assertThat(oop.correct()).isEqualTo(ReviewQuizScores.RECENT_ANSWERS);

        JsonNode quiz = read(get("/api/reviews/quiz"));
        Map<String, Integer> perCourse = new java.util.HashMap<>();
        quiz.get("questions").forEach(q -> perCourse.merge(q.get("courseId").asText(), 1, Integer::sum));
        // DATA : (80 x 5 + 0) / 15 = 27 (poids 93) ; OOP : (80 x 5 + 1000) / 15 = 93 (poids 27) => 8 contre 2
        assertThat(perCourse).containsEntry(DATA, 8).containsEntry(OOP, 2);
        Map<String, JsonNode> themes = new java.util.HashMap<>();
        quiz.get("courses").forEach(t -> themes.put(t.get("courseId").asText(), t));
        assertThat(themes.get(DATA).get("examScorePercent").isNull()).isTrue();
        assertThat(themes.get(DATA).get("quizAnswers").asInt()).isEqualTo(ReviewQuizScores.RECENT_ANSWERS);
        assertThat(themes.get(DATA).get("quizScorePercent").asInt()).isZero();
        assertThat(themes.get(DATA).get("weightingScorePercent").asInt()).isEqualTo(27);
        assertThat(themes.get(OOP).get("quizScorePercent").asInt()).isEqualTo(100);
        assertThat(themes.get(OOP).get("weightingScorePercent").asInt()).isEqualTo(93);
    }
}
