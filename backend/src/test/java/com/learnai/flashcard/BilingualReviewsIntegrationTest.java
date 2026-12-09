package com.learnai.flashcard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import java.util.List;
import java.util.Map;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.AfterEach;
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
 * Story #132 : révisions et quiz de rappel dans la langue du compte. Cartes et questions servies en FR ou en EN avec
 * le MÊME identifiant ; variante FR absente => anglais signalé ; changer de langue ne touche ni au planning SM-2,
 * ni aux échéances, ni à la série quotidienne (comparaison avant / après) ; la relecture des textes d'une séance
 * ({@code GET /api/reviews/cards}) n'écrit rien.
 */
@SpringBootTest
@AutoConfigureMockMvc
class BilingualReviewsIntegrationTest {

    private static final String COURSE = "python-oop-and-modules";
    private static final String ENGLISH_ONLY = COURSE + ":online-english-only";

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
    private FlashcardRepository cards;
    @Autowired
    private MongoTemplate mongo;

    private String userId;
    private Cookie session;

    @BeforeEach
    void setUp() throws Exception {
        users.deleteAll();
        progress.deleteAll();
        states.deleteAll();
        mongo.remove(new Query(), FlashcardStateBackups.COLLECTION);
        mongo.remove(new Query(), NewCardQuota.Counter.class);
        mongo.remove(new Query(), ReviewSessionStart.class);
        mongo.remove(new Query(), "learning_days");
        var registered = Accounts.register(mvc, mailer, "bilingual-reviews@example.com", "secret123456");
        userId = json.readTree(registered.getResponse().getContentAsString()).at("/user/id").asText();
        session = Sessions.cookie(Sessions.token(registered));
        progress.save(new CourseProgress(userId, COURSE, ProgressStatus.VALIDATED, Instant.now()));
    }

    @AfterEach
    void tearDown() {
        cards.deleteById(ENGLISH_ONLY);
    }

    private void accountLocale(String locale) throws Exception {
        mvc.perform(patch("/api/me/locale").cookie(session).contentType(MediaType.APPLICATION_JSON)
                .content("{\"locale\":\"" + locale + "\"}")).andExpect(status().isOk());
    }

    private JsonNode read(MockHttpServletRequestBuilder request) throws Exception {
        return json.readTree(mvc.perform(request.cookie(session)).andExpect(status().isOk()).andReturn()
                .getResponse().getContentAsString());
    }

    private static List<String> ids(JsonNode cardsNode) {
        return StreamSupport.stream(cardsNode.spliterator(), false).map(c -> c.get("id").asText()).toList();
    }

    @Test
    void cardsAreServedInTheLanguageOfTheAccountWithASingleIdentifier() throws Exception {
        accountLocale("fr");
        JsonNode fr = read(get("/api/reviews/due"));
        accountLocale("en");
        JsonNode en = read(get("/api/reviews/due"));

        assertThat(fr.at("/localization/language").asText()).isEqualTo("fr");
        assertThat(en.at("/localization/language").asText()).isEqualTo("en");
        assertThat(ids(fr.get("cards"))).isNotEmpty().isEqualTo(ids(en.get("cards")));
        long translated = 0;
        for (int i = 0; i < fr.get("cards").size(); i++) {
            JsonNode f = fr.get("cards").get(i);
            JsonNode e = en.get("cards").get(i);
            if (!f.get("front").asText().equals(e.get("front").asText())) {
                translated++;
            }
            assertThat(f.get("nextIntervals")).isEqualTo(e.get("nextIntervals"));
        }
        assertThat(translated).as("cartes de l'examen et du rappel traduits").isPositive();
        assertThat(fr.at("/localization/fallbackFields").toString()).doesNotContain("card:");
        // une seule carte par question : aucune « carte française » à part
        assertThat(cards.findByCourseIdIn(List.of(COURSE))).extracting(Flashcard::id).doesNotHaveDuplicates()
                .noneMatch(id -> id.endsWith(":fr") || id.contains("|fr"));
    }

    @Test
    void theDisplayedLanguageHeaderWinsAndAMissingFrenchVariantFallsBackToEnglish() throws Exception {
        accountLocale("en");
        cards.save(new Flashcard(ENGLISH_ONLY, COURSE, null, 999, "English only front", "English only back",
                "English only explanation", null));
        String first = ids(read(get("/api/reviews/due")).get("cards")).get(0);

        JsonNode texts = read(get("/api/reviews/cards").param("ids", first + "," + ENGLISH_ONLY + ",unknown:card")
                .header(ContentLanguage.HEADER, "fr"));
        assertThat(texts.at("/localization/language").asText()).isEqualTo("fr");
        assertThat(ids(texts.get("cards"))).containsExactly(first, ENGLISH_ONLY);
        assertThat(texts.at("/cards/1/front").asText()).isEqualTo("English only front");
        assertThat(texts.at("/localization/fallbackFields").toString())
                .contains("card:" + ENGLISH_ONLY + ".front", "card:" + ENGLISH_ONLY + ".back")
                .doesNotContain("card:" + first + ".front");

        // carte d'un cours non validé : jamais servie
        progress.deleteAll();
        assertThat(read(get("/api/reviews/cards").param("ids", first)).get("cards")).isEmpty();
    }

    @Test
    void changingTheLanguageKeepsTheScheduleTheDueDatesAndTheDailyStreak() throws Exception {
        accountLocale("fr");
        JsonNode due = read(get("/api/reviews/due"));
        List<String> rated = ids(due.get("cards")).subList(0, 3);
        String[] ratings = {"GOOD", "AGAIN", "EASY"};
        for (int i = 0; i < rated.size(); i++) {
            mvc.perform(post("/api/reviews/" + rated.get(i)).cookie(session).contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsString(Map.of("rating", ratings[i])))).andExpect(status().isOk());
        }
        List<ReviewState> statesBefore = new ArrayList<>(states.findAll());
        JsonNode dueBefore = read(get("/api/reviews/due"));
        JsonNode dashboardBefore = read(get("/api/dashboard"));
        long sessionsBefore = mongo.count(new Query(), ReviewSessionStart.class);

        // relecture des textes en anglais (changement de langue pendant la séance) : rien n'est écrit
        read(get("/api/reviews/cards").param("ids", String.join(",", ids(dueBefore.get("cards"))))
                .header(ContentLanguage.HEADER, "en"));
        assertThat(mongo.count(new Query(), ReviewSessionStart.class)).isEqualTo(sessionsBefore);
        assertThat(states.findAll()).containsExactlyInAnyOrderElementsOf(statesBefore);

        accountLocale("en");
        JsonNode dueAfter = read(get("/api/reviews/due"));
        JsonNode dashboardAfter = read(get("/api/dashboard"));

        assertThat(states.findAll()).containsExactlyInAnyOrderElementsOf(statesBefore);
        assertThat(ids(dueAfter.get("cards"))).isEqualTo(ids(dueBefore.get("cards")));
        for (String field : List.of("dueCount", "newCount", "newLaterCount", "validatedCourses")) {
            assertThat(dueAfter.get(field)).as(field).isEqualTo(dueBefore.get(field));
        }
        for (int i = 0; i < dueAfter.get("cards").size(); i++) {
            assertThat(dueAfter.at("/cards/" + i + "/state")).isEqualTo(dueBefore.at("/cards/" + i + "/state"));
            assertThat(dueAfter.at("/cards/" + i + "/nextIntervals"))
                    .isEqualTo(dueBefore.at("/cards/" + i + "/nextIntervals"));
            assertThat(dueAfter.at("/cards/" + i + "/repeat")).isEqualTo(dueBefore.at("/cards/" + i + "/repeat"));
        }
        assertThat(dashboardAfter.get("streak")).isEqualTo(dashboardBefore.get("streak"));
        assertThat(dashboardAfter.get("flashcardsDue")).isEqualTo(dashboardBefore.get("flashcardsDue"));
        assertThat(dashboardAfter.get("examReviewsDue")).isEqualTo(dashboardBefore.get("examReviewsDue"));
        assertThat(dashboardBefore.at("/streak/current").asInt()).isEqualTo(1);
    }

    @Test
    void theRecallQuizIsServedInTheLanguageOfTheAccount() throws Exception {
        String url = "/api/courses/" + COURSE + "/sections/1/recall";
        accountLocale("fr");
        JsonNode fr = read(get(url));
        accountLocale("en");
        JsonNode en = read(get(url));
        assertThat(fr.at("/localization/language").asText()).isEqualTo("fr");
        List<String> frIds = ids(fr.get("questions"));
        assertThat(frIds).containsExactlyInAnyOrderElementsOf(ids(en.get("questions")));
        String id = frIds.get(0);
        String frPrompt = promptOf(fr, id);
        assertThat(frPrompt).isNotEqualTo(promptOf(en, id));
    }

    /**
     * Story #139 : après un changement de langue, la correction d'une question DÉJÀ répondue est relue dans la
     * nouvelle langue ({@code GET .../recall/corrections}) : mêmes identifiants, textes traduits ; une question non
     * répondue n'est jamais corrigée ; rien n'est écrit.
     */
    @Test
    void theCorrectionOfAnAnsweredRecallQuestionIsReadAgainInTheNewLanguage() throws Exception {
        String url = "/api/courses/" + COURSE + "/sections/1/recall";
        JsonNode quiz = read(get(url).header(ContentLanguage.HEADER, "en"));
        JsonNode answered = quiz.get("questions").get(0);
        String id = answered.get("id").asText();
        String other = quiz.get("questions").get(1).get("id").asText();
        String answer = answered.get("type").asText().equals("SHORT_ANSWER") ? "something"
                : answered.get("options").get(0).get("id").asText();
        JsonNode result = json.readTree(mvc.perform(post(url).cookie(session).header(ContentLanguage.HEADER, "en")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("questionId", id, "answer", answer))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        long answers = mongo.getCollection("section_recall_answers").countDocuments();

        JsonNode fr = read(get(url + "/corrections").param("ids", id + "," + other)
                .header(ContentLanguage.HEADER, "fr"));
        JsonNode en = read(get(url + "/corrections").param("ids", id).header(ContentLanguage.HEADER, "en"));

        assertThat(fr.at("/localization/language").asText()).isEqualTo("fr");
        assertThat(fr.get("corrections")).hasSize(1); // la question non répondue n'est pas corrigée
        JsonNode frCorrection = fr.get("corrections").get(0);
        JsonNode enCorrection = en.get("corrections").get(0);
        assertThat(frCorrection.get("questionId").asText()).isEqualTo(id);
        assertThat(frCorrection.get("expectedAnswer")).isEqualTo(result.get("expectedAnswer"));
        assertThat(enCorrection.get("explanation")).isEqualTo(result.get("explanation"));
        assertThat(enCorrection.get("expectedLabel")).isEqualTo(result.get("expectedLabel"));
        assertThat(frCorrection.get("explanation").asText()).isNotEqualTo(result.get("explanation").asText());
        assertThat(fr.at("/localization/fallbackFields").toString()).doesNotContain("question:" + id);
        assertThat(mongo.getCollection("section_recall_answers").countDocuments()).isEqualTo(answers);

        mvc.perform(get(url + "/corrections").cookie(session)).andExpect(status().isBadRequest());
        mvc.perform(get(url + "/corrections").param("ids", "").cookie(session)).andExpect(status().isBadRequest());
    }

    private static String promptOf(JsonNode quiz, String id) {
        for (JsonNode q : quiz.get("questions")) {
            if (q.get("id").asText().equals(id)) {
                return q.get("prompt").asText();
            }
        }
        throw new AssertionError(id);
    }
}
