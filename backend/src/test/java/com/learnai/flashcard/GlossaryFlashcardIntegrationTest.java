package com.learnai.flashcard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.glossary.GlossaryCatalog;
import com.learnai.i18n.ContentLanguage;
import com.learnai.support.Accounts;
import com.learnai.support.InMemoryMongo;
import com.learnai.support.RecordingMailer;
import com.learnai.support.Sessions;
import com.learnai.user.UserRepository;
import jakarta.servlet.http.Cookie;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Story #60 : termes du glossaire d'un cours (définition anglaise) et ajout d'un terme aux flashcards en un clic :
 * idempotent, carte présente dans le paquet sans cours validé, révisable (SM-2), comptée au tableau de bord.
 */
@SpringBootTest
@AutoConfigureMockMvc
class GlossaryFlashcardIntegrationTest {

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
    private MongoTemplate mongo;
    @Autowired
    private ReviewStateRepository states;
    @Autowired
    private GlossaryCatalog catalog;

    private Cookie session;

    @BeforeEach
    void setUp() throws Exception {
        users.deleteAll();
        states.deleteAll();
        mongo.remove(new Query(), GlossaryFlashcard.class);
        mongo.remove(new Query(), FlashcardStateBackups.COLLECTION);
        mongo.remove(new Query(), NewCardQuota.Counter.class);
        session = Sessions.cookie(Sessions.token(Accounts.register(mvc, mailer, "glossary-cards@example.com",
                "secret123456")));
    }

    private JsonNode read(MockHttpServletRequestBuilder request) throws Exception {
        return json.readTree(mvc.perform(request.cookie(session)).andExpect(status().isOk()).andReturn()
                .getResponse().getContentAsString());
    }

    private ResultActions add(String term) throws Exception {
        return mvc.perform(post("/api/glossary/flashcards").cookie(session).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("term", term))));
    }

    private static List<String> ids(JsonNode cards) {
        List<String> ids = new ArrayList<>();
        cards.forEach(c -> ids.add(c.get("id").asText()));
        return ids;
    }

    @Test
    void theCourseListsTheGlossaryTermsItUsesWithTheirEnglishDefinitionInEveryLanguage() throws Exception {
        JsonNode course = read(get("/api/courses/python-basics"));
        JsonNode terms = course.get("glossary");
        assertThat(terms.size()).as("termes du glossaire employés par le cours").isPositive();
        for (JsonNode t : terms) {
            String english = catalog.glossary().find(t.get("id").asText()).orElseThrow().definition().en();
            assertThat(t.get("definition").asText()).isEqualTo(english);
            assertThat(t.get("englishForms").size()).isPositive();
        }
        JsonNode fr = read(get("/api/courses/python-basics").header(ContentLanguage.HEADER, "fr"));
        for (JsonNode t : fr.get("glossary")) {
            assertThat(t.get("definition").asText()).as("infobulle : définition anglaise")
                    .isEqualTo(catalog.glossary().find(t.get("id").asText()).orElseThrow().definition().en());
        }
    }

    @Test
    void aTermIsAddedOnceAndBecomesADueFlashcardWithoutAnyValidatedCourse() throws Exception {
        assertThat(read(get("/api/glossary/flashcards")).get("termIds")).isEmpty();
        assertThat(read(get("/api/reviews/due")).get("cards")).isEmpty();

        String body = add("Neural networks").andExpect(status().isCreated()).andReturn().getResponse()
                .getContentAsString();
        JsonNode added = json.readTree(body);
        assertThat(added.get("termId").asText()).isEqualTo("neural-network");
        assertThat(added.get("cardId").asText()).isEqualTo("glossary:neural-network");
        assertThat(added.get("added").asBoolean()).isTrue();
        JsonNode again = json.readTree(add("neural-network").andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString());
        assertThat(again.get("added").asBoolean()).as("deuxième clic : rien de plus").isFalse();
        assertThat(mongo.count(new Query(), GlossaryFlashcard.class)).isEqualTo(1);
        assertThat(read(get("/api/glossary/flashcards")).get("termIds").get(0).asText()).isEqualTo("neural-network");

        JsonNode due = read(get("/api/reviews/due"));
        assertThat(ids(due.get("cards"))).containsExactly("glossary:neural-network");
        JsonNode card = due.get("cards").get(0);
        assertThat(card.get("courseId").asText()).isEqualTo("glossary");
        assertThat(card.get("front").asText()).isEqualTo("neural network");
        assertThat(card.get("back").asText()).startsWith("A model made of layers");
        assertThat(card.get("explanation").asText()).contains("réseau de neurones");
        assertThat(card.get("isNew").asBoolean()).isTrue();
        assertThat(read(get("/api/roadmap")).get("flashcardsDue").asInt()).as("tableau de bord").isEqualTo(1);

        JsonNode fr = read(get("/api/reviews/due").header(ContentLanguage.HEADER, "fr"));
        assertThat(fr.at("/cards/0/back").asText()).as("vocabulaire anglais dans toutes les langues")
                .startsWith("A model made of layers");
        assertThat(fr.at("/cards/0/explanation").asText()).startsWith("Équivalent français : réseau de neurones.");
        assertThat(fr.at("/localization/fallback").asBoolean()).isFalse();
        JsonNode texts = read(get("/api/reviews/cards").param("ids", "glossary:neural-network"));
        assertThat(ids(texts.get("cards"))).containsExactly("glossary:neural-network");

        mvc.perform(post("/api/reviews/glossary:neural-network").cookie(session)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"rating\":\"GOOD\"}"))
                .andExpect(status().isOk());
        assertThat(states.findAll()).singleElement().satisfies(s -> {
            assertThat(s.cardId()).isEqualTo("glossary:neural-network");
            assertThat(s.courseId()).isEqualTo("glossary");
            assertThat(s.intervalDays()).isEqualTo(1);
        });
        assertThat(read(get("/api/reviews/due")).get("cards")).as("révisée : plus due aujourd'hui").isEmpty();
    }

    @Test
    void unknownTermsAndTermsNotAddedAreRefused() throws Exception {
        add("no such term").andExpect(status().isNotFound());
        mvc.perform(post("/api/glossary/flashcards").cookie(session).contentType(MediaType.APPLICATION_JSON)
                .content("{}")).andExpect(status().isNotFound());
        mvc.perform(post("/api/reviews/glossary:token").cookie(session).contentType(MediaType.APPLICATION_JSON)
                .content("{\"rating\":\"GOOD\"}")).andExpect(status().isNotFound());
        mvc.perform(get("/api/glossary/flashcards")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/glossary/flashcards").contentType(MediaType.APPLICATION_JSON)
                .content("{\"term\":\"token\"}")).andExpect(status().isUnauthorized());
    }

    @Test
    void eachLearnerHasTheirOwnGlossaryCards() throws Exception {
        add("token").andExpect(status().isCreated());
        Cookie other = Sessions.cookie(Sessions.token(Accounts.register(mvc, mailer, "other-glossary@example.com",
                "secret123456")));
        JsonNode due = json.readTree(mvc.perform(get("/api/reviews/due").cookie(other)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertThat(due.get("cards")).isEmpty();
        mvc.perform(post("/api/reviews/glossary:token").cookie(other).contentType(MediaType.APPLICATION_JSON)
                .content("{\"rating\":\"GOOD\"}")).andExpect(status().isNotFound());
    }

    @Test
    void storyOneFortyFiveAFrenchLessonAlsoListsTheFrenchFormsToHighlight() throws Exception {
        JsonNode en = read(get("/api/courses/python-basics").header(ContentLanguage.HEADER, "en"));
        en.get("glossary").forEach(t -> assertThat(t.get("frenchForms")).as("leçon anglaise").isEmpty());
        JsonNode fr = read(get("/api/courses/python-basics").header(ContentLanguage.HEADER, "fr"));
        assertThat(fr.get("glossary").size()).isPositive();
        for (JsonNode t : fr.get("glossary")) {
            List<String> forms = new ArrayList<>();
            t.get("frenchForms").forEach(f -> forms.add(f.asText()));
            assertThat(forms).as(t.get("id").asText())
                    .isEqualTo(catalog.glossary().find(t.get("id").asText()).orElseThrow().frenchForms());
        }
    }

    @Test
    void storyOneFortyFiveATermIsRemovedFromTheFlashcardsAndItsReviewIsKept() throws Exception {
        add("token").andExpect(status().isCreated());
        mvc.perform(post("/api/reviews/glossary:token").cookie(session).contentType(MediaType.APPLICATION_JSON)
                .content("{\"rating\":\"GOOD\"}")).andExpect(status().isOk());
        JsonNode removed = read(delete("/api/glossary/flashcards/token"));
        assertThat(removed.get("removed").asBoolean()).isTrue();
        assertThat(removed.get("cardId").asText()).isEqualTo("glossary:token");
        assertThat(read(get("/api/glossary/flashcards")).get("termIds")).isEmpty();
        assertThat(ids(read(get("/api/reviews/due")).get("cards"))).doesNotContain("glossary:token");
        mvc.perform(post("/api/reviews/glossary:token").cookie(session).contentType(MediaType.APPLICATION_JSON)
                .content("{\"rating\":\"GOOD\"}")).andExpect(status().isNotFound());
        assertThat(states.findAll()).as("état SM-2 gardé").anyMatch(st -> st.id().endsWith("|glossary:token"));
        assertThat(read(delete("/api/glossary/flashcards/token")).get("removed").asBoolean())
                .as("idempotent").isFalse();
        mvc.perform(delete("/api/glossary/flashcards/no-such-term").cookie(session))
                .andExpect(status().isNotFound());
        mvc.perform(delete("/api/glossary/flashcards/token")).andExpect(status().isUnauthorized());
        add("token").andExpect(status().isCreated());
        assertThat(read(get("/api/glossary/flashcards")).get("termIds")).extracting(JsonNode::asText)
                .containsExactly("token");
    }
}
