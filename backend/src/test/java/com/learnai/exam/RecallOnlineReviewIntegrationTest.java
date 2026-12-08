package com.learnai.exam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.learnai.flashcard.FlashcardSeeder;
import com.learnai.support.Accounts;
import com.learnai.support.InMemoryMongo;
import com.learnai.support.RecordingMailer;
import com.learnai.support.Sessions;
import com.learnai.user.UserRepository;
import jakarta.servlet.http.Cookie;
import java.util.ArrayList;
import java.util.List;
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

/**
 * Story #121 : une question de rappel CRÉÉE ou MODIFIÉE en ligne est proposée à la relecture experte (marquée
 * {@code online}), et la banque modifiée est exportée au format des fichiers pour {@code course-review.py
 * adopt-recall} (plus de recopie à la main dans {@code recall/<courseId>.json}).
 */
@SpringBootTest(properties = "app.admin.emails=expert@example.com")
@AutoConfigureMockMvc
class RecallOnlineReviewIntegrationTest {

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
    private RecallFiles files;

    @Autowired
    private FlashcardSeeder flashcardSeeder;

    @Autowired
    private ExpertItemConfirmationRepository confirmations;

    private Cookie expert;
    private Cookie learner;

    @BeforeEach
    void setUp() throws Exception {
        users.deleteAll();
        confirmations.deleteAll();
        expert = Sessions.cookie(Sessions.token(Accounts.register(mvc, mailer, "expert@example.com", "secret123456")));
        learner = Sessions.cookie(Sessions.token(Accounts.register(mvc, mailer, "learner@example.com",
                "secret123456")));
    }

    @AfterEach
    void restore() {
        confirmations.deleteAll();
        banks.deleteAll();
        revisions.deleteAll();
        seeder.load();
        flashcardSeeder.load();
    }

    private JsonNode read(String url) throws Exception {
        return json.readTree(mvc.perform(get(url).cookie(expert)).andExpect(status().isOk()).andReturn()
                .getResponse().getContentAsString());
    }

    private List<JsonNode> recallItems() throws Exception {
        List<JsonNode> recall = new ArrayList<>();
        read("/api/admin/reviews/items?courseId=" + COURSE).get("items").forEach(i -> {
            if (i.get("kind").asText().equals(ExpertReviewService.RECALL)) {
                recall.add(i);
            }
        });
        return recall;
    }

    @Test
    void recallQuestionsEditedOrCreatedOnlineAreReviewedAndExportedForTheFiles() throws Exception {
        mvc.perform(get("/api/admin/recall/edits").cookie(learner)).andExpect(status().isForbidden());
        // rien de modifié en ligne : rien à reporter, aucune question « en ligne »
        JsonNode none = read("/api/admin/recall/edits");
        assertThat(none.get("fileName").asText()).isEqualTo("recall-edits.json");
        assertThat(none.get("format").asText()).isEqualTo(RecallEdits.FORMAT);
        assertThat(none.get("edits").size()).isZero();
        assertThat(recallItems()).hasSize(files.find(COURSE).size()).allMatch(i -> !i.get("online").asBoolean());

        // modification d'une question + création d'une autre, en ligne
        JsonNode bank = read("/api/admin/recall/courses/" + COURSE);
        ArrayNode questions = bank.get("questions").deepCopy();
        String firstId = questions.get(0).get("id").asText();
        ((ObjectNode) questions.get(0)).put("prompt",
                "Which way of running Python suits a first look at an unknown dataset best?");
        ObjectNode created = json.createObjectNode();
        created.put("id", "s1-created-online");
        created.put("section", 1);
        created.put("type", "TRUE_FALSE");
        created.put("prompt", "A notebook keeps the variables of the cells that have already run.");
        created.put("correctOptionId", "true");
        created.put("explanation", "The kernel keeps its state between cells until it restarts.");
        questions.add(created);
        ObjectNode body = json.createObjectNode();
        body.put("fingerprint", bank.get("fingerprint").asText());
        body.set("questions", questions);
        mvc.perform(put("/api/admin/recall/courses/" + COURSE).cookie(expert).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body))).andExpect(status().isOk());

        // relecture experte : version SERVIE, questions en ligne marquées
        List<JsonNode> recall = recallItems();
        assertThat(recall).hasSize(files.find(COURSE).size() + 1);
        JsonNode edited = recall.stream().filter(i -> i.get("questionId").asText().equals(firstId)).findFirst()
                .orElseThrow();
        JsonNode added = recall.stream().filter(i -> i.get("questionId").asText().equals("s1-created-online"))
                .findFirst().orElseThrow();
        assertThat(edited.get("online").asBoolean()).isTrue();
        assertThat(edited.get("prompt").asText()).startsWith("Which way of running Python suits");
        assertThat(added.get("online").asBoolean()).isTrue();
        assertThat(added.get("answer").asText()).isEqualTo("true");
        assertThat(recall.stream().filter(i -> i.get("online").asBoolean())).hasSize(2);
        assertThat(read("/api/admin/reviews/items?courseId=" + COURSE).get("onlineRecall").asInt()).isEqualTo(2);

        // confirmée en ligne : la fiche demande d'abord de reporter la banque (adopt-recall)
        mvc.perform(put("/api/admin/reviews/items/recall/" + COURSE + "/s1-created-online").cookie(expert)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"sha256\":\"" + added.get("sha256").asText() + "\",\"confirmed\":true}"))
                .andExpect(status().isOk());
        String sheet = read("/api/admin/reviews/sheet").get("content").asText();
        assertThat(sheet).contains("adopt-recall --edits recall-edits.json")
                .contains("Recall question (edited online) checked: ")
                .contains("{recall:" + COURSE + ":s1-created-online:" + added.get("sha256").asText() + "}");

        // export au format des fichiers : version de base (fichier livré) + version en ligne
        JsonNode edits = read("/api/admin/recall/edits").get("edits");
        assertThat(edits.size()).isEqualTo(1);
        JsonNode edit = edits.get(0);
        assertThat(edit.get("courseId").asText()).isEqualTo(COURSE);
        assertThat(edit.get("fileFingerprint").asText()).isEqualTo(RecallQuestions.fingerprintOf(files.find(COURSE)));
        assertThat(edit.get("base").size()).isEqualTo(files.find(COURSE).size());
        assertThat(edit.at("/base/0/prompt").asText()).isEqualTo(files.find(COURSE).get(0).prompt());
        assertThat(edit.get("edited").size()).isEqualTo(files.find(COURSE).size() + 1);
        assertThat(edit.at("/edited/0/prompt").asText()).startsWith("Which way of running Python suits");
        assertThat(edit.get("fingerprint").asText()).isEqualTo(banks.findById(COURSE).orElseThrow().fingerprint());
    }

    @Test
    void onlyOnlineVersionsMissingFromTheShippedFilesAreExported() {
        ExamDefinition.Question shipped = files.find(COURSE).get(0);
        RecallBankEntry fromFile = RecallBankEntry.fromFile(COURSE, List.of(shipped), java.time.Instant.EPOCH);
        // modifiée en ligne mais identique au fichier (déjà reportée) : rien
        RecallBankEntry sameAsFile = fromFile.editedOnline(List.of(shipped), java.time.Instant.EPOCH, "a");
        assertThat(RecallEdits.of(List.of(fromFile, sameAsFile), java.util.Map.of(COURSE, List.of(shipped)),
                (c, f) -> null)).isEmpty();
        // créée en ligne sans fichier : base inconnue (null)
        RecallBankEntry onlineOnly = new RecallBankEntry("online-course", List.of(), "x", null, null, true,
                java.time.Instant.EPOCH, "a").editedOnline(List.of(shipped), java.time.Instant.EPOCH, "a");
        List<RecallEdits.Edit> edits = RecallEdits.of(List.of(onlineOnly), java.util.Map.of(), (c, f) -> List.of());
        assertThat(edits).hasSize(1);
        assertThat(edits.get(0).base()).isNull();
        assertThat(ExpertReviewService.isOnline("a", "a")).isFalse();
        assertThat(ExpertReviewService.isOnline("a", "b")).isTrue();
        assertThat(ExpertReviewService.isOnline("a", null)).isTrue();
    }
}
