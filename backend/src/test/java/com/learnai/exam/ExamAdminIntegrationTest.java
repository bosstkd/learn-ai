package com.learnai.exam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.learnai.support.Accounts;
import com.learnai.support.InMemoryMongo;
import com.learnai.support.RecordingMailer;
import com.learnai.support.Sessions;
import com.learnai.user.UserRepository;
import jakarta.servlet.http.Cookie;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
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

/**
 * Story #102 : rôle administrateur ({@code ADMIN_EMAILS}) et administration de la banque d'examen : export des
 * modifications faites en base, édition journalisée (chaque version intermédiaire tracée), arbitrage des conflits
 * de fusion champ par champ, journal tenu à jour pour les modifications directes en base.
 */
@SpringBootTest(properties = "app.admin.emails=Admin@Example.com, other@example.com")
@AutoConfigureMockMvc
class ExamAdminIntegrationTest {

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
    private ExamBankSeeder seeder;

    @Autowired
    private ExamQuestionRepository questions;

    @Autowired
    private ExamQuestionRevisionRepository revisions;

    @Autowired
    private ExamMergeConflictRepository conflicts;

    @Autowired
    private ExamQuestionJournal journal;

    @Autowired
    private com.learnai.flashcard.FlashcardRepository flashcards;

    @Autowired
    private org.springframework.data.mongodb.core.MongoTemplate mongo;

    private Cookie admin;
    private Cookie learner;

    @BeforeEach
    void setUp() throws Exception {
        users.deleteAll();
        MvcResult registered = Accounts.register(mvc, mailer, "admin@example.com", "secret123456");
        admin = Sessions.cookie(Sessions.token(registered));
        learner = Sessions.cookie(Sessions.token(Accounts.register(mvc, mailer, "learner@example.com",
                "secret123456")));
    }

    @AfterEach
    void restoreBank() {
        mongo.remove(new org.springframework.data.mongodb.core.query.Query(), ExamQuestionJournal.DIRECT_EDITS);
        questions.deleteAll();
        conflicts.deleteAll();
        seeder.load();
    }

    private ExamQuestion first() {
        return questions.findByCourseIdOrderByPositionAsc(COURSE).stream()
                .filter(q -> q.type() == ExamDefinition.QuestionType.CHOICE).findFirst().orElseThrow();
    }

    private JsonNode body(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString());
    }

    @Test
    void onlyConfiguredAdministratorsReachTheAdministration() throws Exception {
        mvc.perform(get("/api/admin/exams/edits")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/exams/edits").cookie(learner)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Access denied."));
        mvc.perform(get("/api/admin/exams/edits").cookie(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(0));
        // le front sait s'il doit proposer l'écran « Admin »
        mvc.perform(get("/api/auth/me").cookie(admin)).andExpect(jsonPath("$.admin").value(true));
        mvc.perform(get("/api/auth/me").cookie(learner)).andExpect(jsonPath("$.admin").value(false));
    }

    @Test
    void everyVersionSavedFromTheAdministrationIsJournaledAndExported() throws Exception {
        ExamQuestion q = first();
        String url = "/api/admin/exams/questions/" + COURSE + "/" + q.questionId();
        JsonNode detail = body(mvc.perform(get(url).cookie(admin)).andExpect(status().isOk()).andReturn());
        assertThat(detail.get("fingerprint").asText()).isEqualTo(q.fingerprint());
        assertThat(detail.get("editedInDatabase").asBoolean()).isFalse();

        // deux modifications successives entre deux démarrages : les deux versions sont tracées
        String fingerprint = detail.get("fingerprint").asText();
        for (String explanation : List.of("First fix.", "Second fix.")) {
            ObjectNode question = (ObjectNode) detail.get("question").deepCopy();
            question.put("explanation", explanation);
            detail = body(mvc.perform(put(url).cookie(admin).contentType(MediaType.APPLICATION_JSON)
                            .content(json.writeValueAsString(Map.of("fingerprint", fingerprint, "question", question))))
                    .andExpect(status().isOk()).andReturn());
            fingerprint = detail.get("fingerprint").asText();
        }
        assertThat(questions.findById(q.id()).orElseThrow().explanation()).isEqualTo("Second fix.");
        assertThat(revisions.findByQuestionKeyOrderByRecordedAtAsc(q.id()))
                .extracting(r -> r.content().explanation())
                .contains(q.explanation(), "First fix.", "Second fix.");
        assertThat(detail.get("revisions")).hasSizeGreaterThanOrEqualTo(3);
        assertThat(detail.at("/revisions/0/question/explanation").asText()).isEqualTo("Second fix.");

        // l'export (entrée de course-review.py adopt) est téléchargeable depuis l'écran Admin
        JsonNode edits = body(mvc.perform(get("/api/admin/exams/edits").cookie(admin)).andReturn());
        assertThat(edits.get("count").asInt()).isEqualTo(1);
        assertThat(edits.at("/edits/0/edited/explanation").asText()).isEqualTo("Second fix.");
        assertThat(edits.at("/edits/0/changedFields/0").asText()).isEqualTo("explanation");

        // version affichée périmée => 409 ; question incohérente => 400 ; inconnue => 404
        ObjectNode question = (ObjectNode) detail.get("question").deepCopy();
        mvc.perform(put(url).cookie(admin).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("fingerprint", q.fingerprint(), "question", question))))
                .andExpect(status().isConflict());
        question.put("correctOptionId", "no-such-option");
        mvc.perform(put(url).cookie(admin).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("fingerprint", fingerprint, "question", question))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid exam question."))
                .andExpect(jsonPath("$.errors.question").exists());
        mvc.perform(get("/api/admin/exams/questions/" + COURSE + "/nope").cookie(admin))
                .andExpect(status().isNotFound());
        mvc.perform(put(url).cookie(learner).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void directDatabaseEditsAreJournaledByTheSweepWithoutARestart() {
        ExamQuestion q = first();
        ExamQuestion once = withExplanation(q, "Direct edit 1.");
        questions.save(once);
        assertThat(journal.sweep()).isEqualTo(1);
        ExamQuestion twice = withExplanation(q, "Direct edit 2.");
        questions.save(twice);
        assertThat(journal.sweep()).isEqualTo(1);
        assertThat(journal.sweep()).isZero();
        assertThat(revisions.findByQuestionKeyOrderByRecordedAtAsc(q.id()))
                .extracting(ExamQuestionRevision::fingerprint)
                .contains(once.fingerprint(), twice.fingerprint());
    }

    @Test
    void aMergeConflictIsArbitratedFieldByFieldByAnAdministrator() throws Exception {
        ExamQuestion file = createConflict();
        JsonNode list = body(mvc.perform(get("/api/admin/exams/conflicts").cookie(admin))
                .andExpect(status().isOk()).andReturn());
        assertThat(list).hasSize(1);
        assertThat(list.at("/0/questionId").asText()).isEqualTo(file.questionId());
        assertThat(list.at("/0/current").asBoolean()).isTrue();
        assertThat(list.at("/0/fields/0/name").asText()).isEqualTo("explanation");
        // story #131 : la version du fichier a sa variante française ({en, fr}) ; la base, l'anglais seul
        assertThat(list.at("/0/fields/0/file/en").asText()).isEqualTo(file.explanation());
        assertThat(list.at("/0/fields/0/database").asText()).isEqualTo("Database explanation.");

        String url = "/api/admin/exams/conflicts/" + COURSE + "/" + file.questionId();
        mvc.perform(post(url).cookie(admin).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"keepDatabase\":[\"prompt\"]}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.keepDatabase").exists());
        mvc.perform(post(url).cookie(admin).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"keepDatabase\":[\"explanation\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.question.explanation").value("Database explanation."))
                .andExpect(jsonPath("$.editedInDatabase").value(true));
        assertThat(questions.findById(file.id()).orElseThrow().explanation()).isEqualTo("Database explanation.");
        assertThat(conflicts.count()).isZero();
        mvc.perform(post(url).cookie(admin).contentType(MediaType.APPLICATION_JSON).content("{\"keepDatabase\":[]}"))
                .andExpect(status().isNotFound());
        // la version rétablie est à reporter dans le fichier relu (export / adopt)
        JsonNode edits = body(mvc.perform(get("/api/admin/exams/edits").cookie(admin)).andReturn());
        assertThat(edits.at("/edits/0/edited/explanation").asText()).isEqualTo("Database explanation.");
    }

    @Test
    void aConflictOvertakenByAnotherChangeCanOnlyBeDismissed() throws Exception {
        ExamQuestion file = createConflict();
        questions.save(withExplanation(file, "Changed again."));
        JsonNode list = body(mvc.perform(get("/api/admin/exams/conflicts").cookie(admin)).andReturn());
        assertThat(list.at("/0/current").asBoolean()).isFalse();
        String url = "/api/admin/exams/conflicts/" + COURSE + "/" + file.questionId();
        mvc.perform(post(url).cookie(admin).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"keepDatabase\":[\"explanation\"]}"))
                .andExpect(status().isConflict());
        mvc.perform(delete(url).cookie(admin)).andExpect(status().isNoContent());
        mvc.perform(delete(url).cookie(admin)).andExpect(status().isNotFound());
        assertThat(questions.findById(file.id()).orElseThrow().explanation()).isEqualTo("Changed again.");
    }

    /** Story #103 : une question enregistrée depuis l'écran Admin met sa flashcard à jour AUSSITÔT. */
    @Test
    void aQuestionSavedFromTheAdministrationUpdatesItsFlashcardAtOnce() throws Exception {
        ExamQuestion q = first();
        String cardId = com.learnai.flashcard.Flashcard.idOf(COURSE, q.questionId());
        assertThat(flashcards.findById(cardId).orElseThrow().explanation()).isEqualTo(q.explanation());
        String url = "/api/admin/exams/questions/" + COURSE + "/" + q.questionId();
        JsonNode detail = body(mvc.perform(get(url).cookie(admin)).andReturn());
        ObjectNode question = (ObjectNode) detail.get("question").deepCopy();
        question.put("explanation", "Fixed from the Admin screen.");
        mvc.perform(put(url).cookie(admin).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("fingerprint", q.fingerprint(), "question", question))))
                .andExpect(status().isOk());
        assertThat(flashcards.findById(cardId).orElseThrow().explanation()).isEqualTo("Fixed from the Admin screen.");
        // restauration de la banque (AfterEach) => la carte suit aussi
        restoreBank();
        assertThat(flashcards.findById(cardId).orElseThrow().explanation()).isEqualTo(q.explanation());
    }

    /**
     * Story #103 : deux modifications directes RAPPROCHÉES faites avec l'outil mongosh
     * ({@code scripts/mongosh/learnai-exam-edit.js}, qui dépose avant/après dans la file) : un seul passage du journal
     * inscrit TOUTES les versions, datées de la modification ; la flashcard suit.
     */
    @Test
    void quickDirectEditsMadeWithTheMongoshToolAreAllJournaled() {
        ExamQuestion q = first();
        ExamQuestion once = withExplanation(q, "Mongosh edit 1.");
        ExamQuestion twice = withExplanation(q, "Mongosh edit 2.");
        questions.save(twice);
        Instant t1 = Instant.parse("2026-12-04T10:00:00Z");
        queueDirectEdit(q, once, t1);
        queueDirectEdit(once, twice, t1.plusSeconds(1));
        assertThat(journal.sweep()).isEqualTo(2);
        assertThat(mongo.getCollection(ExamQuestionJournal.DIRECT_EDITS).countDocuments()).isZero();
        List<ExamQuestionRevision> history = revisions.findByQuestionKeyOrderByRecordedAtAsc(q.id());
        assertThat(history).extracting(r -> r.content().explanation())
                .containsSubsequence("Mongosh edit 1.", "Mongosh edit 2.");
        assertThat(history).filteredOn(r -> r.fingerprint().equals(once.fingerprint()))
                .extracting(ExamQuestionRevision::recordedAt, ExamQuestionRevision::origin)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(t1, ExamQuestionRevision.Origin.DATABASE));
        assertThat(journal.sweep()).isZero();
        assertThat(flashcards.findById(com.learnai.flashcard.Flashcard.idOf(COURSE, q.questionId())).orElseThrow()
                .explanation()).isEqualTo("Mongosh edit 2.");
    }

    @Test
    void anUnreadableQueuedEditIsLeftInTheQueue() {
        mongo.getCollection(ExamQuestionJournal.DIRECT_EDITS).insertOne(new org.bson.Document("questionKey", "x")
                .append("after", new org.bson.Document("_id", "x").append("position", "not a number"))
                .append("editedAt", new java.util.Date()));
        assertThat(journal.sweep()).isZero();
        assertThat(mongo.getCollection(ExamQuestionJournal.DIRECT_EDITS).countDocuments()).isEqualTo(1);
    }

    /** Ce que dépose {@code learnaiEditExamQuestion} : documents bruts d'avant et d'après, date de la modification. */
    private void queueDirectEdit(ExamQuestion before, ExamQuestion after, Instant at) {
        org.bson.Document beforeDoc = new org.bson.Document();
        org.bson.Document afterDoc = new org.bson.Document();
        mongo.getConverter().write(before, beforeDoc);
        mongo.getConverter().write(after, afterDoc);
        mongo.getCollection(ExamQuestionJournal.DIRECT_EDITS).insertOne(new org.bson.Document("questionKey", before.id())
                .append("before", beforeDoc).append("after", afterDoc).append("editedAt", java.util.Date.from(at)));
    }

    /** Ancienne version du fichier importée puis modifiée en base ; le fichier actuel change le même champ. */
    private ExamQuestion createConflict() {
        ExamQuestion file = first();
        ExamQuestion previousFile = ExamQuestion.of(COURSE, file.position(), new ExamDefinition.Question(
                file.questionId(), file.prompt(), file.options(), file.correctOptionId(), "Previous explanation.",
                file.type(), file.acceptedAnswers(), file.section(), file.formerIds()));
        revisions.save(ExamQuestionRevision.of(previousFile, ExamQuestionRevision.Origin.FILE, Instant.now()));
        questions.save(withExplanation(previousFile, "Database explanation."));
        assertThat(seeder.load()).isEqualTo(1);
        assertThat(questions.findById(file.id()).orElseThrow().explanation()).isEqualTo(file.explanation());
        assertThat(conflicts.findById(file.id())).isPresent();
        return file;
    }

    private static ExamQuestion withExplanation(ExamQuestion q, String explanation) {
        return new ExamQuestion(q.id(), q.courseId(), q.questionId(), q.position(), q.type(), q.prompt(), q.options(),
                q.correctOptionId(), q.acceptedAnswers(), explanation, q.section(), q.formerIds(), q.sourceSha256());
    }
}
