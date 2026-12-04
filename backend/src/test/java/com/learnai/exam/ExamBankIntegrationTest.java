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

    @Autowired
    private com.learnai.flashcard.FlashcardSeeder flashcardSeeder;

    @Autowired
    private com.learnai.flashcard.FlashcardRepository flashcards;

    @Autowired
    private ExamCourseDurations durations;

    @AfterEach
    void restoreBank() {
        // la base fait foi : une modification faite en base n'est plus écrasée, on repart des fichiers
        questions.deleteAll();
        seeder.load();
        flashcardSeeder.load();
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

    // --- Story #99 : la base fait foi, l'import ne l'écrase plus à chaque démarrage ---

    private ExamQuestion withPrompt(ExamQuestion q, String prompt) {
        return new ExamQuestion(q.id(), q.courseId(), q.questionId(), q.position(), q.type(), prompt, q.options(),
                q.correctOptionId(), q.acceptedAnswers(), q.explanation(), q.section(), q.formerIds(),
                q.sourceSha256());
    }

    @Test
    void aQuestionEditedInTheDatabaseSurvivesARestartAndFeedsItsFlashcard() throws Exception {
        ExamQuestion first = questions.findByCourseIdOrderByPositionAsc(COURSE).get(0);
        assertThat(first.sourceSha256()).isEqualTo(first.fingerprint());
        questions.save(withPrompt(first, "Edited in MongoDB: " + first.prompt()));

        assertThat(seeder.load()).as("file unchanged: nothing written").isZero();
        ExamQuestion kept = questions.findById(first.id()).orElseThrow();
        assertThat(kept.prompt()).startsWith("Edited in MongoDB: ");
        assertThat(kept.editedInDatabase()).isTrue();
        assertThat(bank.find(COURSE).orElseThrow().questions().get(0).prompt()).startsWith("Edited in MongoDB: ");

        // les flashcards sont tirées de la banque EN BASE
        flashcardSeeder.load();
        assertThat(flashcards.findById(com.learnai.flashcard.Flashcard.idOf(COURSE, first.questionId())).orElseThrow()
                .front()).startsWith("Edited in MongoDB: ");
    }

    @Test
    void aNewVersionOfTheFileReplacesTheDatabaseEdit() {
        ExamQuestion first = questions.findByCourseIdOrderByPositionAsc(COURSE).get(0);
        // importée d'une version antérieure du fichier, puis modifiée en base
        ExamQuestion older = withPrompt(first, "Older file version.").withSource("0".repeat(64));
        questions.save(older);

        assertThat(seeder.load()).isEqualTo(1);
        assertThat(questions.findById(first.id())).contains(first);
        assertThat(seeder.load()).isZero();
    }

    @Test
    void aQuestionAuthoredInTheDatabaseIsKeptAndServed() {
        ExamQuestion authored = new ExamQuestion(ExamQuestion.idOf(COURSE, "db-only"), COURSE, "db-only", 50,
                ExamDefinition.QuestionType.TRUE_FALSE, "A question can be written directly in the database.",
                ExamDefinition.TRUE_FALSE_OPTIONS, ExamDefinition.TRUE, List.of(), "The database is the source.", 1);
        questions.save(authored);

        assertThat(seeder.load()).isZero();
        assertThat(questions.findById(authored.id())).contains(authored);
        assertThat(bank.find(COURSE).orElseThrow().questions()).extracting(ExamDefinition.Question::id)
                .contains("db-only");
    }

    @Test
    void anInconsistentBankEditedInTheDatabaseIsNotServed() throws Exception {
        ExamQuestion choice = questions.findByCourseIdOrderByPositionAsc(COURSE).stream()
                .filter(q -> q.type() == ExamDefinition.QuestionType.CHOICE).findFirst().orElseThrow();
        questions.save(new ExamQuestion(choice.id(), choice.courseId(), choice.questionId(), choice.position(),
                choice.type(), choice.prompt(), choice.options(), "no-such-option", choice.acceptedAnswers(),
                choice.explanation(), choice.section(), choice.formerIds(), choice.sourceSha256()));
        assertThat(bank.find(COURSE)).isEmpty();
        assertThat(bank.all()).doesNotContainKey(COURSE).isNotEmpty();
        List<Integer> orders = contents.findById(COURSE).orElseThrow().getSections().stream()
                .map(CourseSection::order).toList();
        readings.save(new CourseReading(CourseReading.key(userId, COURSE), userId, COURSE, orders, Instant.now()));
        mvc.perform(get("/api/exams/" + COURSE).cookie(Sessions.cookie(token))).andExpect(status().isNotFound());
    }

    @Test
    void examDurationsAreReadFromTheDatabase() {
        assertThat(durations.durationsByCourse(List.of(COURSE, "no-such-course")))
                .containsOnlyKeys(COURSE)
                .extractingByKey(COURSE).extracting(com.learnai.roadmap.CourseDuration::examMinutes)
                .isEqualTo(ExamDefinition.QUESTIONS_PER_ATTEMPT * ExamDefinition.MINUTES_PER_QUESTION);
        questions.deleteAll(questions.findByCourseIdOrderByPositionAsc(COURSE));
        assertThat(durations.durationsByCourse(List.of(COURSE))).isEmpty();
        assertThat(durations.durationsByCourse(List.of())).isEmpty();
    }

    // --- Story #101 : modifications faites en base tracées, listées et fusionnées ---

    @Autowired
    private ExamQuestionRevisionRepository revisions;

    @Test
    void aDatabaseEditIsTracedListedForTheOperatorAndMergedWithTheNextFileVersion() throws Exception {
        revisions.deleteAll();
        assertThat(seeder.load()).isZero();
        ExamQuestion file = questions.findByCourseIdOrderByPositionAsc(COURSE).get(0);
        assertThat(revisions.findById(ExamQuestionRevision.idOf(file.id(), file.fingerprint())))
                .as("the imported file version is journaled (base of later merges)").isPresent()
                .get().extracting(ExamQuestionRevision::origin).isEqualTo(ExamQuestionRevision.Origin.FILE);

        // version précédente du fichier (explication différente), importée puis corrigée en base
        ExamQuestion previousFile = ExamQuestion.of(COURSE, file.position(), new ExamDefinition.Question(
                file.questionId(), file.prompt(), file.options(), file.correctOptionId(), "Previous explanation.",
                file.type(), file.acceptedAnswers(), file.section(), file.formerIds()));
        revisions.save(ExamQuestionRevision.of(previousFile, ExamQuestionRevision.Origin.FILE, Instant.now()));
        questions.save(withPrompt(previousFile, "Fixed in MongoDB: " + file.prompt()));

        // interface d'exploitation : la modification est listée au format du fichier, avec sa base
        JsonNode report = json.readTree(mvc.perform(get("/actuator/examedits")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertThat(report.get("count").asInt()).isEqualTo(1);
        JsonNode edit = report.get("edits").get(0);
        assertThat(edit.get("questionId").asText()).isEqualTo(file.questionId());
        assertThat(edit.get("kind").asText()).isEqualTo("edited");
        assertThat(edit.at("/base/explanation").asText()).isEqualTo("Previous explanation.");
        assertThat(edit.at("/edited/prompt").asText()).startsWith("Fixed in MongoDB: ");
        assertThat(edit.get("changedFields")).extracting(JsonNode::asText).containsExactly("prompt");
        mvc.perform(get("/actuator/examedits").with(r -> {
            r.setRemoteAddr("10.0.0.9");
            return r;
        })).andExpect(r -> assertThat(r.getResponse().getStatus()).as("outside the container").isIn(401, 403));

        // redémarrage avec la nouvelle version du fichier : fusion, rien n'est perdu
        assertThat(seeder.load()).isEqualTo(1);
        ExamQuestion merged = questions.findById(file.id()).orElseThrow();
        assertThat(merged.prompt()).startsWith("Fixed in MongoDB: ");
        assertThat(merged.explanation()).isEqualTo(file.explanation());
        assertThat(merged.sourceSha256()).isEqualTo(file.sourceSha256());
        assertThat(revisions.findByQuestionKeyOrderByRecordedAtAsc(file.id()))
                .extracting(ExamQuestionRevision::origin).contains(ExamQuestionRevision.Origin.DATABASE);
        assertThat(seeder.load()).isZero();
    }
}
