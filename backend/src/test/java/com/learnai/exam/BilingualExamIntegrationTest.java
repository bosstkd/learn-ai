package com.learnai.exam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.course.CourseContentRepository;
import com.learnai.course.CourseReading;
import com.learnai.course.CourseReadingRepository;
import com.learnai.course.CourseSection;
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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
 * Story #130 : examen bilingue de bout en bout sur l'examen FRANÇAIS livré ({@code i18n/fr/exams/python-oop-and-modules.json}) :
 * mêmes identifiants dans les deux langues, langue changée entre le chargement et l'envoi sans nouveau tirage ni
 * effet sur le score, réponses courtes françaises acceptées, cours validé en FR = module suivant débloqué en EN.
 */
@SpringBootTest
@AutoConfigureMockMvc
class BilingualExamIntegrationTest {

    private static final String COURSE = "python-oop-and-modules";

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
    private ExamAttemptRepository attempts;
    @Autowired
    private ExamDrawRepository draws;
    @Autowired
    private CourseReadingRepository readings;
    @Autowired
    private CourseContentRepository contents;
    @Autowired
    private ExamCatalog catalog;

    private String userId;
    private Cookie session;

    @BeforeEach
    void setUp() throws Exception {
        users.deleteAll();
        progress.deleteAll();
        attempts.deleteAll();
        draws.deleteAll();
        readings.deleteAll();
        var registered = Accounts.register(mvc, mailer, "bilingual-exam@example.com", "secret123456");
        userId = json.readTree(registered.getResponse().getContentAsString()).at("/user/id").asText();
        session = Sessions.cookie(Sessions.token(registered));
        List<Integer> orders = contents.findById(COURSE).orElseThrow().getSections().stream()
                .map(CourseSection::order).toList();
        readings.save(new CourseReading(CourseReading.key(userId, COURSE), userId, COURSE, orders, Instant.now()));
    }

    private JsonNode get(String path, String language) throws Exception {
        return json.readTree(mvc.perform(
                        org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(path).cookie(session)
                                .header(ContentLanguage.HEADER, language))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private JsonNode submit(Map<String, String> answers, String language) throws Exception {
        return json.readTree(mvc.perform(post("/api/exams/" + COURSE + "/attempts").cookie(session)
                        .header(ContentLanguage.HEADER, language).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("answers", answers))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private ExamDefinition.Question question(String id) {
        return catalog.find(COURSE).orElseThrow().questions().stream().filter(q -> q.id().equals(id)).findFirst()
                .orElseThrow();
    }

    private static List<String> ids(JsonNode exam) {
        List<String> ids = new ArrayList<>();
        exam.get("questions").forEach(q -> ids.add(q.get("id").asText()));
        return ids;
    }

    /** Bonnes réponses, en FRANÇAIS et sans accents pour les réponses courtes ; les {@code wrong} dernières fausses. */
    private Map<String, String> frenchAnswers(List<String> asked, int wrong) {
        Map<String, String> answers = new LinkedHashMap<>();
        for (int i = 0; i < asked.size(); i++) {
            ExamDefinition.Question q = question(asked.get(i));
            boolean right = i < asked.size() - wrong;
            if (q.isShortAnswer()) {
                String french = q.fr().acceptedAnswers().get(0);
                answers.put(q.id(), right ? java.text.Normalizer.normalize(french, java.text.Normalizer.Form.NFD)
                        .replaceAll("\\p{M}", "").toUpperCase() : "réponse fausse");
            } else {
                answers.put(q.id(), right ? q.correctOptionId() : q.options().stream().map(ExamDefinition.Option::id)
                        .filter(o -> !o.equals(q.correctOptionId())).findFirst().orElseThrow());
            }
        }
        return answers;
    }

    @Test
    void theExamIsServedInEachLanguageWithTheSameQuestionAndOptionIds() throws Exception {
        JsonNode fr = get("/api/exams/" + COURSE, "fr");
        List<String> asked = ids(fr);
        assertThat(fr.at("/localization/language").asText()).isEqualTo("fr");
        assertThat(fr.at("/localization/fallbackFields").toString()).doesNotContain("question:");
        JsonNode first = fr.get("questions").get(0);
        assertThat(first.get("prompt").asText()).isEqualTo(question(first.get("id").asText()).fr().prompt());

        // langue changée avant l'envoi : mêmes questions, AUCUN nouveau tirage
        Instant drawnAt = draws.findById(ExamDraw.key(userId, COURSE)).orElseThrow().drawnAt();
        JsonNode en = get("/api/exams/" + COURSE + "/draw", "en");
        assertThat(ids(en)).containsExactlyElementsOf(asked);
        assertThat(draws.findById(ExamDraw.key(userId, COURSE)).orElseThrow().drawnAt()).isEqualTo(drawnAt);
        for (int i = 0; i < asked.size(); i++) {
            JsonNode q = en.get("questions").get(i);
            assertThat(q.get("prompt").asText()).isEqualTo(question(asked.get(i)).prompt());
            List<String> frOptions = new ArrayList<>();
            fr.get("questions").forEach(f -> {
                if (f.get("id").asText().equals(q.get("id").asText())) {
                    f.get("options").forEach(o -> frOptions.add(o.get("id").asText()));
                }
            });
            List<String> enOptions = new ArrayList<>();
            q.get("options").forEach(o -> enOptions.add(o.get("id").asText()));
            assertThat(enOptions).containsExactlyInAnyOrderElementsOf(frOptions);
        }
    }

    @Test
    void changingLanguageBetweenLoadingAndSubmittingGivesTheSameScoreAndCorrection() throws Exception {
        List<String> asked = ids(get("/api/exams/" + COURSE, "fr"));
        Map<String, String> answers = frenchAnswers(asked, 1);
        get("/api/exams/" + COURSE + "/draw", "en");
        JsonNode graded = submit(answers, "en");
        assertThat(graded.get("correct").asInt()).isEqualTo(4);
        assertThat(graded.get("scorePercent").asInt()).isEqualTo(80);
        assertThat(graded.get("passed").asBoolean()).isTrue();

        JsonNode latestFr = get("/api/exams/" + COURSE + "/attempts/latest", "fr").get("result");
        JsonNode latestEn = get("/api/exams/" + COURSE + "/attempts/latest", "en").get("result");
        for (JsonNode replay : List.of(latestFr, latestEn)) {
            assertThat(replay.get("scorePercent").asInt()).isEqualTo(graded.get("scorePercent").asInt());
            assertThat(replay.get("passThresholdPercent")).isEqualTo(graded.get("passThresholdPercent"));
            for (int i = 0; i < asked.size(); i++) {
                assertThat(replay.get("corrections").get(i).get("questionId"))
                        .isEqualTo(graded.get("corrections").get(i).get("questionId"));
                assertThat(replay.get("corrections").get(i).get("correct"))
                        .isEqualTo(graded.get("corrections").get(i).get("correct"));
            }
        }
        String id = latestFr.get("corrections").get(0).get("questionId").asText();
        assertThat(latestFr.get("corrections").get(0).get("explanation").asText()).isEqualTo(question(id).fr().explanation());
        assertThat(latestEn.get("corrections").get(0).get("explanation").asText()).isEqualTo(question(id).explanation());
        assertThat(attempts.findAll()).hasSize(1);
    }

    @Test
    void anExamPassedInFrenchUnlocksTheNextModuleInEnglish() throws Exception {
        for (String other : List.of("python-basics", "python-data-structures", "python-numpy-pandas")) {
            progress.save(new CourseProgress(userId, other, ProgressStatus.VALIDATED, Instant.now()));
        }
        JsonNode before = get("/api/roadmap", "en");
        assertThat(stepStatus(before, "mathematics")).isEqualTo("LOCKED");

        List<String> asked = ids(get("/api/exams/" + COURSE, "fr"));
        JsonNode graded = submit(frenchAnswers(asked, 0), "fr");
        assertThat(graded.get("passed").asBoolean()).isTrue();
        assertThat(graded.at("/validation/unlockedSteps/0/id").asText()).isEqualTo("mathematics");

        JsonNode en = get("/api/roadmap", "en");
        JsonNode fr = get("/api/roadmap", "fr");
        assertThat(stepStatus(en, "mathematics")).isEqualTo("AVAILABLE").isEqualTo(stepStatus(fr, "mathematics"));
        assertThat(en.get("progress")).isEqualTo(fr.get("progress"));
        // tentatives et historique identiques dans les deux langues
        JsonNode historyEn = get("/api/exams/" + COURSE + "/attempts", "en");
        JsonNode historyFr = get("/api/exams/" + COURSE + "/attempts", "fr");
        ((com.fasterxml.jackson.databind.node.ObjectNode) historyEn).remove("localization");
        ((com.fasterxml.jackson.databind.node.ObjectNode) historyFr).remove("localization");
        assertThat(historyEn).isEqualTo(historyFr);
    }

    @Test
    void withoutACurrentDrawTheTextsCannotBeReloaded() throws Exception {
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/exams/" + COURSE + "/draw")
                .cookie(session)).andExpect(status().isConflict());
    }

    private static String stepStatus(JsonNode roadmap, String stepId) {
        for (JsonNode step : roadmap.get("steps")) {
            if (step.get("id").asText().equals(stepId)) {
                return step.get("status").asText();
            }
        }
        throw new AssertionError("step " + stepId);
    }
}
