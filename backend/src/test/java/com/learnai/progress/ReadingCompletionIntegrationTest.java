package com.learnai.progress;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.activity.ActivityKind;
import com.learnai.activity.LearningDay;
import com.learnai.course.CourseContentRepository;
import com.learnai.support.Accounts;
import com.learnai.support.RecordingMailer;
import com.learnai.support.Sessions;
import com.learnai.support.SharedContextIntegrationTest;
import java.time.LocalDate;
import java.time.ZoneId;
import org.bson.Document;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * Story #161 : une section n'est TERMINÉE que si sa fin a été vue ET si le temps de lecture actif crédité sur elle
 * suffit ; un défilement rapide jusqu'en bas reste une simple lecture, la fin vue renvoyée plus tard termine la
 * section.
 */
class ReadingCompletionIntegrationTest extends SharedContextIntegrationTest {

    private static final String ZONE = "Europe/Paris";
    private static final String COURSE = "python-basics";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private RecordingMailer mailer;
    @Autowired
    private ObjectMapper json;
    @Autowired
    private MongoTemplate mongo;
    @Autowired
    private CourseContentRepository contents;
    @Autowired
    private ProgressService progress;

    private String userId;
    private String token;

    @BeforeEach
    void setUp() throws Exception {
        MvcResult registered = Accounts.register(mvc, mailer, "skimmer-" + System.nanoTime() + "@example.com",
                "secret123456");
        userId = json.readTree(registered.getResponse().getContentAsString()).at("/user/id").asText();
        token = Sessions.token(registered);
        // fuseau déclaré avant toute action (jour d'apprentissage du fuseau de l'apprenant)
        mvc.perform(get("/api/dashboard").header("X-Time-Zone", ZONE).cookie(Sessions.cookie(token)))
                .andExpect(status().isOk());
    }

    @AfterEach
    void restore() {
        progress.useSkimWordsPerMinute(ReadingCompletion.DEFAULT_SKIM_WORDS_PER_MINUTE);
    }

    private JsonNode endSeen(int section) throws Exception {
        String body = mvc.perform(put("/api/progress/" + COURSE).cookie(Sessions.cookie(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"section\":" + section + ",\"reachedEnd\":true}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.readTree(body);
    }

    private LearningDay today() {
        return mongo.findById(LearningDay.key(userId, LocalDate.now(ZoneId.of(ZONE)).toString()), LearningDay.class);
    }

    private Document reading() {
        return mongo.getCollection("course_section_reads").find(new Document("_id", userId + "|" + COURSE)).first();
    }

    @Test
    void aFastScrollToTheEndIsOnlyAReadingUntilEnoughActiveTimeHasBeenCredited() throws Exception {
        int words = contents.findById(COURSE).orElseThrow().getSections().get(0).wordCount();
        int required = ReadingCompletion.requiredSeconds(words, ReadingCompletion.DEFAULT_SKIM_WORDS_PER_MINUTE);

        JsonNode fast = endSeen(1); // fin vue sans aucun temps de lecture
        assertThat(fast.at("/sectionCompleted").asBoolean()).isFalse();
        assertThat(fast.at("/completionAvailableInSeconds").asInt()).isEqualTo(required);
        assertThat(fast.at("/readSections").toString()).isEqualTo("[1]"); // la section reste lue (examen)
        assertThat(today().kinds()).containsExactly(ActivityKind.SECTION_READ);
        assertThat(reading().get("completedSections")).isNull();
        assertThat(reading().get("completionDates")).isNull();

        // une partie du temps : il en manque encore (temps réel crédité par la route de la story #63)
        mvc.perform(post("/api/progress/" + COURSE + "/time").cookie(Sessions.cookie(token))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"section\":1,\"seconds\":2}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.creditedSeconds").value(2));
        assertThat(endSeen(1).at("/completionAvailableInSeconds").asInt()).isEqualTo(required - 2);
        assertThat(today().kinds()).containsExactly(ActivityKind.SECTION_READ);

        // assez de temps de lecture : la fin vue termine la section, une seule fois
        com.learnai.support.ReadingTime.credit(mongo, userId, COURSE, 1, required);
        JsonNode done = endSeen(1);
        assertThat(done.at("/sectionCompleted").asBoolean()).isTrue();
        assertThat(done.at("/completionAvailableInSeconds").isNull()).isTrue();
        assertThat(today().kinds()).containsExactlyInAnyOrder(ActivityKind.SECTION_READ,
                ActivityKind.SECTION_COMPLETED);
        assertThat(reading().getList("completedSections", Integer.class)).containsExactly(1);
        assertThat(reading().getList("completionDates", java.util.Date.class)).hasSize(1);

        JsonNode again = endSeen(1); // déjà terminée : rien de plus
        assertThat(again.at("/sectionCompleted").asBoolean()).isTrue();
        assertThat(again.at("/completionAvailableInSeconds").isNull()).isTrue();
        assertThat(reading().getList("completionDates", java.util.Date.class)).hasSize(1);
    }

    @Test
    void timeSpentOnAnotherSectionDoesNotCount() throws Exception {
        com.learnai.support.ReadingTime.credit(mongo, userId, COURSE, 2, 500);
        assertThat(endSeen(1).at("/sectionCompleted").asBoolean()).isFalse();
    }

    @Test
    void aSimpleDisplayNeverAsksForReadingTimeAndTheRuleCanBeTurnedOff() throws Exception {
        String body = mvc.perform(put("/api/progress/" + COURSE).cookie(Sessions.cookie(token))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"section\":1}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        JsonNode shown = json.readTree(body);
        assertThat(shown.at("/sectionCompleted").asBoolean()).isFalse();
        assertThat(shown.at("/completionAvailableInSeconds").isNull()).isTrue();

        progress.useSkimWordsPerMinute(0); // READING_COMPLETION_SKIM_WPM=0 : fin vue suffit (comportement #156)
        assertThat(endSeen(1).at("/sectionCompleted").asBoolean()).isTrue();
    }
}
