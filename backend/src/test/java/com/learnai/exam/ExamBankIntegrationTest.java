package com.learnai.exam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.course.CourseContentRepository;
import com.learnai.course.CourseReading;
import com.learnai.course.CourseReadingRepository;
import com.learnai.course.CourseSection;
import com.learnai.support.Accounts;
import com.learnai.support.InMemoryMongo;
import com.learnai.support.RecordingMailer;
import com.learnai.support.Sessions;
import com.learnai.user.UserRepository;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.IndexInfo;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * Banque de questions EN BASE (collection {@code exam_questions}) : écrite au démarrage depuis les fichiers
 * d'examen ({@link ExamBankSeeder}), c'est elle (et non les fichiers en mémoire) que servent les routes d'examen.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ExamBankIntegrationTest {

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
    private ExamCatalog catalog;

    @Autowired
    private ExamBankSeeder seeder;

    @Autowired
    private ExamBank bank;

    @Autowired
    private ExamQuestionRepository questions;

    @Autowired
    private ExamAttemptRepository attempts;

    @Autowired
    private ExamDrawRepository draws;

    @Autowired
    private CourseContentRepository contents;

    @Autowired
    private CourseReadingRepository readings;

    @Autowired
    private MongoTemplate mongo;

    private String userId;
    private String token;

    @BeforeEach
    void setUp() throws Exception {
        users.deleteAll();
        attempts.deleteAll();
        draws.deleteAll();
        readings.deleteAll();
        MvcResult registered = Accounts.register(mvc, mailer, "bank@example.com", "secret123456");
        userId = json.readTree(registered.getResponse().getContentAsString()).at("/user/id").asText();
        token = Sessions.token(registered);
    }

    @AfterEach
    void restoreBank() {
        seeder.load();
    }

    private JsonNode loadExam() throws Exception {
        List<Integer> orders = contents.findById(COURSE).orElseThrow().getSections().stream()
                .map(CourseSection::order).toList();
        readings.save(new CourseReading(CourseReading.key(userId, COURSE), userId, COURSE, orders, Instant.now()));
        MvcResult loaded = mvc.perform(get("/api/exams/" + COURSE).cookie(Sessions.cookie(token)))
                .andExpect(status().isOk()).andReturn();
        return json.readTree(loaded.getResponse().getContentAsString());
    }

    @Test
    void everyQuestionOfEveryExamFileIsStoredInMongoDbInFileOrder() {
        List<ExamQuestion> expected = catalog.all().values().stream()
                .flatMap(exam -> ExamQuestion.bankOf(exam).stream()).toList();
        assertThat(questions.count()).isEqualTo(expected.size());
        assertThat(questions.findAll()).containsExactlyInAnyOrderElementsOf(expected);
        for (ExamDefinition exam : catalog.all().values()) {
            // relu depuis la base : identique au fichier (types, options vrai/faux, réponses acceptées, sections)
            assertThat(bank.find(exam.courseId())).contains(exam);
        }
        assertThat(mongo.indexOps(ExamQuestion.class).getIndexInfo()).extracting(IndexInfo::getName)
                .contains("ix_exam_questions_course_position");
    }

    @Test
    void seedingIsIdempotentAndRemovesQuestionsThatLeftTheFiles() {
        assertThat(seeder.load()).isZero();
        ExamQuestion stale = ExamQuestion.of(COURSE, 99, ExamDefinition.Question.trueFalse("q-retired",
                "This statement was removed from the file.", true, "Removed."));
        questions.save(stale);
        ExamQuestion edited = questions.findByCourseIdOrderByPositionAsc(COURSE).get(0);
        questions.save(ExamQuestion.of(COURSE, edited.position(),
                edited.toQuestion().withSection(edited.section() == null ? 1 : edited.section() + 1)));

        assertThat(seeder.load()).isEqualTo(2);
        assertThat(questions.findById(stale.id())).isEmpty();
        assertThat(questions.findById(edited.id())).contains(edited);
        assertThat(seeder.load()).isZero();
    }

    @Test
    void theExamIsServedFromTheDatabaseNotFromTheFilesInMemory() throws Exception {
        // la base change (ex. correction appliquée par le seeder d'une autre instance) : la route la sert aussitôt
        List<ExamQuestion> stored = questions.findByCourseIdOrderByPositionAsc(COURSE);
        questions.saveAll(stored.stream().map(q -> new ExamQuestion(q.id(), q.courseId(), q.questionId(),
                q.position(), q.type(), "Stored in MongoDB: " + q.prompt(), q.options(), q.correctOptionId(),
                q.acceptedAnswers(), q.explanation(), q.section())).toList());

        JsonNode exam = loadExam();
        assertThat(exam.get("questionBankSize").asInt()).isEqualTo(stored.size());
        Map<String, String> prompts = stored.stream()
                .collect(Collectors.toMap(ExamQuestion::questionId, ExamQuestion::prompt));
        assertThat(exam.get("questions")).hasSize(ExamDefinition.QUESTIONS_PER_ATTEMPT).allSatisfy(q ->
                assertThat(q.get("prompt").asText()).isEqualTo("Stored in MongoDB: " + prompts.get(q.get("id").asText())));
        // les fichiers en mémoire, eux, n'ont pas changé
        assertThat(catalog.find(COURSE).orElseThrow().questions().get(0).prompt()).doesNotStartWith("Stored in");
    }

    @Test
    void aCourseWhoseBankIsMissingFromTheDatabaseHasNoExam() throws Exception {
        questions.deleteAll(questions.findByCourseIdOrderByPositionAsc(COURSE));
        List<Integer> orders = contents.findById(COURSE).orElseThrow().getSections().stream()
                .map(CourseSection::order).toList();
        readings.save(new CourseReading(CourseReading.key(userId, COURSE), userId, COURSE, orders, Instant.now()));
        mvc.perform(get("/api/exams/" + COURSE).cookie(Sessions.cookie(token)))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.message").value("Exam not found."));
        mvc.perform(get("/api/exams/" + COURSE + "/attempts").cookie(Sessions.cookie(token)))
                .andExpect(status().isNotFound());

        seeder.load();
        loadExam();
    }
}
