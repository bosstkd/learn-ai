package com.learnai.exam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.support.Accounts;
import com.learnai.support.InMemoryMongo;
import com.learnai.support.RecordingMailer;
import com.learnai.support.Sessions;
import com.learnai.user.UserRepository;
import jakarta.servlet.http.Cookie;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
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
 * Story #103 : relecture EXPERTE en ligne des affirmations vrai/faux et des liens question -> section : l'expert
 * (administrateur) les confirme un par un sur l'écran Admin, puis télécharge la fiche cochée que
 * {@code course-review.py confirm} reporte dans le registre.
 */
@SpringBootTest(properties = "app.admin.emails=expert@example.com")
@AutoConfigureMockMvc
class ExpertReviewIntegrationTest {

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
    private ExpertItemConfirmationRepository confirmations;

    @Autowired
    private ObjectMapper json;

    @Autowired
    private RecallFiles recallFiles;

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

    private JsonNode items(String query) throws Exception {
        return json.readTree(mvc.perform(get("/api/admin/reviews/items" + query).cookie(expert))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    @Test
    void theExpertConfirmsItemsOneByOneAndDownloadsTheTickedSheet() throws Exception {
        mvc.perform(get("/api/admin/reviews/items").cookie(learner)).andExpect(status().isForbidden());
        JsonNode all = items("");
        // aujourd'hui : rien n'est confirmé dans le registre (75 vrai/faux, 375 liens (story #57), story #111 : 192 rappels)
        assertThat(all.get("pending").asInt()).isEqualTo(642);
        assertThat(all.get("confirmedOnline").asInt()).isZero();

        JsonNode course = items("?courseId=python-basics");
        JsonNode link = course.at("/items/0");
        assertThat(link.get("kind").asText()).isEqualTo("link");
        assertThat(link.get("sectionTitle").asText()).isNotBlank();
        JsonNode tf = null;
        for (JsonNode item : course.get("items")) {
            if (item.get("kind").asText().equals("tf")) {
                tf = item;
                break;
            }
        }
        assertThat(tf).isNotNull();
        assertThat(tf.get("answer").asText()).isIn("true", "false");
        // Story #111 : chaque question de RAPPEL livrée se confirme elle aussi une par une.
        JsonNode recall = null;
        int recallItems = 0;
        for (JsonNode item : course.get("items")) {
            if (item.get("kind").asText().equals("recall")) {
                recall = recall == null ? item : recall;
                recallItems++;
            }
        }
        assertThat(recallItems).isEqualTo(recallFiles.find("python-basics").size());
        ExamDefinition.Question first = recallFiles.find("python-basics").get(0);
        assertThat(recall.get("questionId").asText()).isEqualTo(first.id());
        assertThat(recall.get("sha256").asText()).isEqualTo(ExpertReviewService.recallSha256(first));
        assertThat(recall.get("section").asInt()).isEqualTo(first.section());
        assertThat(recall.get("sectionTitle").asText()).isNotBlank();
        assertThat(recall.get("explanation").asText()).isEqualTo(first.explanation());

        String linkUrl = "/api/admin/reviews/items/link/python-basics/" + link.get("questionId").asText();
        mvc.perform(put(linkUrl).cookie(expert).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sha256\":\"" + "0".repeat(64) + "\",\"confirmed\":true}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(StaleExamEditException.ITEM));
        mvc.perform(put(linkUrl).cookie(expert).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        mvc.perform(put("/api/admin/reviews/items/link/python-basics/nope").cookie(expert)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"sha256\":\"x\",\"confirmed\":true}"))
                .andExpect(status().isNotFound());
        for (JsonNode item : new JsonNode[] {link, tf, recall}) {
            mvc.perform(put("/api/admin/reviews/items/" + item.get("kind").asText() + "/python-basics/"
                            + item.get("questionId").asText()).cookie(expert).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"sha256\":\"" + item.get("sha256").asText() + "\",\"confirmed\":true}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.confirmation.reviewer").value("expert@example.com"));
        }
        assertThat(items("").get("confirmedOnline").asInt()).isEqualTo(3);

        JsonNode download = json.readTree(mvc.perform(get("/api/admin/reviews/sheet").cookie(expert))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(download.get("fileName").asText()).isEqualTo("expert-confirmations.md");
        String sheet = download.get("content").asText();
        Matcher token = pythonItemToken().matcher(sheet);
        int ticked = 0;
        while (token.find()) {
            ticked++;
        }
        assertThat(ticked).isEqualTo(3);
        assertThat(sheet).contains("{recall:python-basics:" + recall.get("questionId").asText() + ":"
                + recall.get("sha256").asText() + "}").contains("Recall question checked: ");
        assertThat(sheet).contains("- [x] ").contains("{link:python-basics:" + link.get("questionId").asText() + ":"
                + link.get("sha256").asText() + "}").contains("--reviewer \"expert@example.com\"");

        // confirmation retirée
        mvc.perform(put(linkUrl).cookie(expert).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sha256\":\"" + link.get("sha256").asText() + "\",\"confirmed\":false}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.confirmation").doesNotExist());
        assertThat(items("").get("confirmedOnline").asInt()).isEqualTo(2);
    }

    @Test
    void aConfirmationOfAnOlderContentNoLongerCounts() {
        ExpertItemConfirmation old = new ExpertItemConfirmation("link:c:q", "link", "c", "q", "a".repeat(64),
                "expert@example.com", java.time.Instant.EPOCH);
        assertThat(ExpertReviewService.confirmationOf(old, "a".repeat(64))).isNotNull();
        assertThat(ExpertReviewService.confirmationOf(old, "b".repeat(64))).isNull();
        assertThat(ExpertReviewService.confirmationOf(null, "a".repeat(64))).isNull();
    }

    /** Jeton d'élément tel que {@code course-review.py confirm} le lit (ITEM_TOKEN du script, même syntaxe en Java). */
    static Pattern pythonItemToken() throws java.io.IOException {
        String script = Files.readString(Path.of("../scripts/course-review.py"));
        Matcher m = Pattern.compile("ITEM_TOKEN = re\\.compile\\(r\"(.+)\"\\)").matcher(script);
        assertThat(m.find()).as("ITEM_TOKEN in scripts/course-review.py").isTrue();
        return Pattern.compile("^- \\[x\\] .*" + m.group(1), Pattern.MULTILINE);
    }
}
