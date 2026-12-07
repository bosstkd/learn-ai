package com.learnai.exam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.learnai.flashcard.Flashcard;
import com.learnai.flashcard.FlashcardRepository;
import com.learnai.flashcard.FlashcardSeeder;
import com.learnai.support.Accounts;
import com.learnai.support.InMemoryMongo;
import com.learnai.support.RecordingMailer;
import com.learnai.support.Sessions;
import com.learnai.user.UserRepository;
import jakarta.servlet.http.Cookie;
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
import org.springframework.test.web.servlet.ResultActions;

/**
 * Story #111 : la banque de RAPPEL est importée en base et modifiable en ligne par un administrateur, comme la banque
 * d'examen : validation (règles des fichiers, section, examen en base), écriture conditionnée par l'empreinte,
 * journal de toutes les versions, base qui fait foi au redémarrage, reprise du fichier livré ; les apprenants et
 * les flashcards suivent sans redéploiement.
 */
@SpringBootTest(properties = "app.admin.emails=editor@example.com")
@AutoConfigureMockMvc
class RecallAdminIntegrationTest {

    private static final String COURSE = "python-basics";
    private static final String URL = "/api/admin/recall/courses/" + COURSE;

    @DynamicPropertySource
    static void mongoProperties(DynamicPropertyRegistry registry) {
        InMemoryMongo.register(registry);
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private RecordingMailer mailer;

    @Autowired
    private UserRepository users;

    @Autowired
    private ObjectMapper json;

    @Autowired
    private RecallBankRepository banks;

    @Autowired
    private RecallBankRevisionRepository revisions;

    @Autowired
    private RecallBankSeeder seeder;

    @Autowired
    private RecallBank bank;

    @Autowired
    private RecallFiles files;

    @Autowired
    private ExamBank exams;

    @Autowired
    private FlashcardSeeder flashcardSeeder;

    @Autowired
    private FlashcardRepository flashcards;

    private Cookie editor;
    private Cookie learner;

    @BeforeEach
    void setUp() throws Exception {
        users.deleteAll();
        editor = Sessions.cookie(Sessions.token(Accounts.register(mvc, mailer, "editor@example.com", "secret123456")));
        learner = Sessions.cookie(Sessions.token(Accounts.register(mvc, mailer, "reader@example.com",
                "secret123456")));
    }

    @AfterEach
    void restore() {
        banks.deleteAll();
        revisions.deleteAll();
        seeder.load();
        flashcardSeeder.load();
    }

    private JsonNode view() throws Exception {
        return json.readTree(mvc.perform(get(URL).cookie(editor)).andExpect(status().isOk()).andReturn()
                .getResponse().getContentAsString());
    }

    private ResultActions save(String fingerprint, JsonNode questions) throws Exception {
        ObjectNode body = json.createObjectNode();
        body.put("fingerprint", fingerprint);
        body.set("questions", questions);
        return mvc.perform(put(URL).cookie(editor).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body)));
    }

    @Test
    void theDeliveredRecallBankIsImportedAndServedFromTheDatabase() throws Exception {
        assertThat(banks.findById(COURSE)).isPresent();
        assertThat(bank.find(COURSE)).isEqualTo(files.find(COURSE));
        assertThat(revisions.findByCourseIdOrderByRecordedAtDesc(COURSE)).hasSize(1);
        mvc.perform(get(URL).cookie(learner)).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/recall/courses/nope").cookie(editor)).andExpect(status().isNotFound());
        JsonNode view = view();
        assertThat(view.get("fromFiles").asBoolean()).isTrue();
        assertThat(view.get("editedOnline").asBoolean()).isFalse();
        assertThat(view.get("questions").size()).isEqualTo(files.find(COURSE).size());
        assertThat(view.get("sections").size()).isGreaterThanOrEqualTo(3);
        assertThat(view.get("languageIssues").size()).isZero();
    }

    @Test
    void anAdministratorEditsTheRecallBankOnlineAndEveryVersionIsJournaled() throws Exception {
        JsonNode view = view();
        ArrayNode questions = view.get("questions").deepCopy();
        ObjectNode first = (ObjectNode) questions.get(0);
        String edited = "Which way of running Python suits a first look at an unknown dataset best?";
        first.put("prompt", edited);

        save("0".repeat(64), questions).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(StaleExamEditException.RECALL));

        ArrayNode unknownSection = questions.deepCopy();
        ((ObjectNode) unknownSection.get(0)).put("section", 99);
        save(view.get("fingerprint").asText(), unknownSection).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(RecallBankAdmin.INVALID))
                .andExpect(jsonPath("$.errors.questions").value(org.hamcrest.Matchers.containsString("section 99")));

        ArrayNode repeatsExam = questions.deepCopy();
        ((ObjectNode) repeatsExam.get(0)).put("prompt", exams.find(COURSE).orElseThrow().questions().get(0).prompt());
        save(view.get("fingerprint").asText(), repeatsExam).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.questions")
                        .value(org.hamcrest.Matchers.containsString("repeats an exam question")));

        // Story #112 : une reformulation proche (mêmes termes, autre ordre) est refusée elle aussi.
        ArrayNode paraphrasesExam = questions.deepCopy();
        ExamDefinition.Question examQuestion = exams.find(COURSE).orElseThrow().questions().get(0);
        ((ObjectNode) paraphrasesExam.get(0)).put("prompt", "Reworded: " + examQuestion.prompt().toUpperCase());
        save(view.get("fingerprint").asText(), paraphrasesExam).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.questions")
                        .value(org.hamcrest.Matchers.containsString("paraphrases exam question " + examQuestion.id())));

        JsonNode saved = json.readTree(save(view.get("fingerprint").asText(), questions)
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(saved.get("editedOnline").asBoolean()).isTrue();
        assertThat(saved.at("/questions/0/prompt").asText()).isEqualTo(edited);

        // Servie aux apprenants et reportée dans la flashcard de rappel, sans redémarrage.
        assertThat(bank.find(COURSE).get(0).prompt()).isEqualTo(edited);
        String questionId = first.get("id").asText();
        assertThat(flashcards.findById(Flashcard.recallIdOf(COURSE, questionId)).orElseThrow().front())
                .isEqualTo(edited);

        // Journal : version livrée puis version en ligne (auteur noté), la plus récente d'abord.
        JsonNode history = json.readTree(mvc.perform(get(URL + "/revisions").cookie(editor))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(history.size()).isEqualTo(2);
        assertThat(history.at("/0/origin").asText()).isEqualTo("DATABASE");
        assertThat(history.at("/0/current").asBoolean()).isTrue();
        assertThat(history.at("/0/recordedBy").asText()).isEqualTo("editor@example.com");
        assertThat(history.at("/1/origin").asText()).isEqualTo("FILE");

        // La base fait foi au redémarrage.
        seeder.load();
        assertThat(bank.find(COURSE).get(0).prompt()).isEqualTo(edited);

        // L'ancienne empreinte ne permet plus d'écrire.
        save(view.get("fingerprint").asText(), questions).andExpect(status().isConflict());

        // Reprise du fichier livré : journalisée, la banque suit de nouveau le fichier.
        JsonNode reverted = json.readTree(mvc.perform(post(URL + "/revert").cookie(editor))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(reverted.get("editedOnline").asBoolean()).isFalse();
        assertThat(bank.find(COURSE)).isEqualTo(files.find(COURSE));
        assertThat(flashcards.findById(Flashcard.recallIdOf(COURSE, questionId)).orElseThrow().front())
                .isEqualTo(files.find(COURSE).get(0).prompt());
        assertThat(revisions.findByCourseIdOrderByRecordedAtDesc(COURSE)).hasSize(2);
    }

    @Test
    void anEmptyBankRemovesTheRecallQuestionsOfTheCourse() throws Exception {
        JsonNode view = view();
        save(view.get("fingerprint").asText(), json.createArrayNode()).andExpect(status().isOk())
                .andExpect(jsonPath("$.questions.length()").value(0));
        assertThat(bank.find(COURSE)).isEmpty();
        assertThat(flashcards.findById(Flashcard.recallIdOf(COURSE, files.find(COURSE).get(0).id()))
                .map(Flashcard::retiredAt)).isPresent().get().isNotNull();
    }
}
