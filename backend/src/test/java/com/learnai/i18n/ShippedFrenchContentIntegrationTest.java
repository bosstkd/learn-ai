package com.learnai.i18n;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.support.Accounts;
import com.learnai.support.InMemoryMongo;
import com.learnai.support.RecordingMailer;
import com.learnai.support.Sessions;
import com.learnai.user.UserRepository;
import jakarta.servlet.http.Cookie;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * Story #129 : variantes françaises LIVRÉES (i18n/fr : roadmap, questionnaire de positionnement, leçons ; story #131 :
 * tout le contenu) servies selon la langue affichée par l'interface (X-Content-Language), code des blocs
 * identique dans les deux langues.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ShippedFrenchContentIntegrationTest {

    private static final String COURSE = "python-oop-and-modules";
    private static final Pattern CODE = Pattern.compile("(?s)```[^\\n]*\\n.*?```");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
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

    private Cookie session;

    @BeforeEach
    void setUp() throws Exception {
        users.deleteAll();
        MvcResult registered = Accounts.register(mvc, mailer, "shipped-fr@example.com", "secret123456");
        session = Sessions.cookie(Sessions.token(registered));
    }

    private JsonNode getJson(String path, String language) throws Exception {
        MvcResult result = mvc.perform(get(path).cookie(session).header(ContentLanguage.HEADER, language))
                .andExpect(status().isOk()).andReturn();
        return json.readTree(result.getResponse().getContentAsString());
    }

    private static List<String> fallbacks(JsonNode body, String prefix) {
        List<String> fields = new ArrayList<>();
        body.at("/localization/fallbackFields").forEach(f -> {
            if (f.asText().startsWith(prefix)) {
                fields.add(f.asText());
            }
        });
        return fields;
    }

    private static List<String> codeBlocks(JsonNode course) {
        List<String> blocks = new ArrayList<>();
        course.get("sections").forEach(s -> {
            Matcher m = CODE.matcher(s.get("markdown").asText());
            while (m.find()) {
                blocks.add(m.group());
            }
        });
        return blocks;
    }

    @Test
    void theRoadmapModulesAreServedInFrenchWithoutFallback() throws Exception {
        JsonNode fr = getJson("/api/roadmap", "fr");
        assertThat(fr.at("/steps/0/title").asText()).isEqualTo("Python");
        assertThat(fr.at("/steps/0/description").asText()).startsWith("Maîtrisez le langage de l'IA");
        assertThat(fr.at("/steps/2/title").asText()).isEqualTo("Apprentissage automatique");
        assertThat(fallbacks(fr, "step:")).isEmpty();
        assertThat(fallbacks(fr, "course:")).isEmpty();
        assertThat(fallbacks(fr, "roadmap:")).isEmpty();
        JsonNode en = getJson("/api/roadmap", "en");
        assertThat(en.at("/steps/2/title").asText()).isEqualTo("Machine Learning");
        // même progression, mêmes statuts : la langue ne change que les textes
        assertThat(en.get("progress")).isEqualTo(fr.get("progress"));
    }

    @Test
    void theLessonIsServedInFrenchWithTheSameCodeBlocks() throws Exception {
        JsonNode fr = getJson("/api/courses/" + COURSE, "fr");
        JsonNode en = getJson("/api/courses/" + COURSE, "en");
        assertThat(fr.get("title").asText()).isEqualTo("Modules, paquets et POO");
        assertThat(fr.at("/sections/0/title").asText()).isEqualTo("Modules et paquets");
        assertThat(fr.at("/sections/2/keyTakeaways/0").asText()).startsWith("Les classes regroupent");
        assertThat(fr.at("/lessonSummary/0").asText()).startsWith("Les modules et les paquets");
        assertThat(fallbacks(fr, "course:" + COURSE)).isEmpty();
        assertThat(fr.at("/localization/language").asText()).isEqualTo("fr");
        assertThat(en.at("/sections/0/title").asText()).isEqualTo("Modules and packages");
        assertThat(codeBlocks(fr)).isNotEmpty().isEqualTo(codeBlocks(en));

        JsonNode takeaways = getJson("/api/courses/" + COURSE + "/takeaways", "fr");
        assertThat(takeaways.at("/sections/1/title").asText()).isEqualTo("Environnements virtuels et pip");
    }

    /** Story #131 : TOUT le contenu livré est traduit (le repli champ par champ : ContentLanguageIntegrationTest). */
    @Test
    void theFirstLessonOfTheRoadmapIsServedInFrenchWithoutAnyFallback() throws Exception {
        JsonNode fr = getJson("/api/courses/python-basics", "fr");
        JsonNode en = getJson("/api/courses/python-basics", "en");
        assertThat(fr.get("title").asText()).isEqualTo("Les bases de Python");
        assertThat(fallbacks(fr, "course:python-basics")).isEmpty();
        assertThat(fr.at("/sections/0/title").asText()).isNotEqualTo(en.at("/sections/0/title").asText());
        assertThat(codeBlocks(fr)).isNotEmpty().isEqualTo(codeBlocks(en));
    }

    @Test
    void thePlacementQuestionnaireIsServedInFrench() throws Exception {
        JsonNode fr = getJson("/api/placement/questionnaire", "fr");
        assertThat(fr.get("title").asText()).isEqualTo("Questionnaire de positionnement");
        assertThat(fr.at("/questions/0/prompt").asText()).isEqualTo("Quel est votre objectif principal ?");
        assertThat(fallbacks(fr, "placement:")).isEmpty();
        JsonNode en = getJson("/api/placement/questionnaire", "en");
        assertThat(en.at("/questions/0/prompt").asText()).isEqualTo("What is your main goal?");
    }
}
