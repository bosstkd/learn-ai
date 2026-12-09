package com.learnai.i18n;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.course.CourseContentSeeder;
import com.learnai.roadmap.RoadmapSeeder;
import com.learnai.support.Accounts;
import com.learnai.support.InMemoryMongo;
import com.learnai.support.RecordingMailer;
import com.learnai.support.Sessions;
import com.learnai.user.ContentLanguages;
import com.learnai.user.UserRepository;
import jakarta.servlet.http.Cookie;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * Story #128 : contenu servi dans la langue de l'apprenant (compte, puis Accept-Language, puis anglais), repli
 * anglais signalé champ par champ, jamais de réponse vide ni d'erreur à cause d'une variante manquante (repli
 * PARTIEL : titre du cours en français, sections absentes). Variantes françaises de test écrites dans un dossier
 * temporaire ({@code app.content.translations-dir}) : titre du module {@code python} et du cours
 * {@code python-basics} seulement.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ContentLanguageIntegrationTest {

    private static final Path DIR = translations();

    static Path translations() {
        try {
            Path dir = Files.createTempDirectory("learnai-i18n-it");
            Path roadmap = Files.createDirectories(dir.resolve("fr/roadmap"));
            Files.writeString(roadmap.resolve("ai-engineer.json"), """
                    {"id": "ai-engineer", "title": "Devenir AI engineer",
                     "steps": [{"id": "python", "title": "Les bases de Python",
                                "courses": [{"id": "python-basics", "title": "Python : les bases"}]}]}
                    """);
            dir.toFile().deleteOnExit();
            return dir.resolve("fr");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        InMemoryMongo.register(registry);
        registry.add("app.content.translations-dir", () -> "file:" + DIR);
        registry.add("app.content.locale-cache-ttl", () -> "PT0S");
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
    private ContentLanguages languages;
    @Autowired
    private RoadmapSeeder roadmapSeeder;
    @Autowired
    private CourseContentSeeder contentSeeder;

    private Cookie session;

    @BeforeEach
    void setUp() throws Exception {
        users.deleteAll();
        languages.clearCache();
        MvcResult registered = Accounts.register(mvc, mailer, "lang@example.com", "secret123456");
        session = Sessions.cookie(Sessions.token(registered));
    }

    private JsonNode getJson(String path, String acceptLanguage) throws Exception {
        MvcResult result = mvc.perform(get(path).cookie(session).header(HttpHeaders.ACCEPT_LANGUAGE, acceptLanguage))
                .andExpect(status().isOk()).andReturn();
        return json.readTree(result.getResponse().getContentAsString());
    }

    private void accountLocale(String locale) throws Exception {
        mvc.perform(patch("/api/me/locale").cookie(session).contentType(MediaType.APPLICATION_JSON)
                .content("{\"locale\":\"" + locale + "\"}")).andExpect(status().is2xxSuccessful());
    }

    private static List<String> fallbackFields(JsonNode body) {
        List<String> fields = new ArrayList<>();
        body.at("/localization/fallbackFields").forEach(f -> fields.add(f.asText()));
        return fields;
    }

    private static JsonNode course(JsonNode roadmap, String id) {
        for (JsonNode step : roadmap.get("steps")) {
            for (JsonNode c : step.get("courses")) {
                if (c.get("id").asText().equals(id)) {
                    return c;
                }
            }
        }
        throw new AssertionError(id);
    }

    @Test
    void acceptLanguageFrenchServesTheFrenchVariantsAndFlagsEachEnglishFallback() throws Exception {
        JsonNode roadmap = getJson("/api/roadmap", "fr-FR,fr;q=0.9,en;q=0.5");
        assertThat(roadmap.get("title").asText()).isEqualTo("Devenir AI engineer");
        assertThat(roadmap.at("/steps/0/title").asText()).isEqualTo("Les bases de Python");
        assertThat(course(roadmap, "python-basics").get("title").asText()).isEqualTo("Python : les bases");
        // pas de variante : anglais, jamais vide, et le champ porte son indicateur de repli
        assertThat(course(roadmap, "python-basics").get("summary").asText()).isNotBlank();
        assertThat(course(roadmap, "math-calculus").get("title").asText()).isNotBlank();
        assertThat(roadmap.at("/localization/language").asText()).isEqualTo("fr");
        assertThat(roadmap.at("/localization/fallback").asBoolean()).isTrue();
        assertThat(fallbackFields(roadmap)).contains("course:python-basics.summary", "course:math-calculus.title",
                "roadmap:ai-engineer.description").doesNotContain("course:python-basics.title", "step:python.title");
    }

    @Test
    void theAccountLocaleWinsOverAcceptLanguage() throws Exception {
        accountLocale("fr");
        assertThat(getJson("/api/roadmap", "en-GB").at("/steps/0/title").asText()).isEqualTo("Les bases de Python");
        accountLocale("en");
        JsonNode english = getJson("/api/roadmap", "fr-FR");
        assertThat(english.at("/steps/0/title").asText()).isEqualTo("Python");
        assertThat(english.at("/localization/fallback").asBoolean()).isFalse();
        assertThat(fallbackFields(english)).isEmpty();
    }

    @Test
    void theLanguageDisplayedByTheInterfaceWinsOverTheAccount() throws Exception {
        // story #129 : en-tête X-Content-Language = langue affichée, suivie aussitôt (profil pas encore enregistré)
        accountLocale("en");
        MvcResult french = mvc.perform(get("/api/roadmap").cookie(session)
                        .header(ContentLanguage.HEADER, "fr").header(HttpHeaders.ACCEPT_LANGUAGE, "en"))
                .andExpect(status().isOk()).andReturn();
        assertThat(json.readTree(french.getResponse().getContentAsString()).at("/steps/0/title").asText())
                .isEqualTo("Les bases de Python");
        accountLocale("fr");
        MvcResult english = mvc.perform(get("/api/roadmap").cookie(session).header(ContentLanguage.HEADER, "en"))
                .andExpect(status().isOk()).andReturn();
        assertThat(json.readTree(english.getResponse().getContentAsString()).at("/steps/0/title").asText())
                .isEqualTo("Python");
        // valeur non prise en charge : ignorée (compte)
        MvcResult unknown = mvc.perform(get("/api/roadmap").cookie(session).header(ContentLanguage.HEADER, "de"))
                .andExpect(status().isOk()).andReturn();
        assertThat(json.readTree(unknown.getResponse().getContentAsString()).at("/steps/0/title").asText())
                .isEqualTo("Les bases de Python");
    }

    @Test
    void withoutAccountLocaleNorHeaderEnglishIsServed() throws Exception {
        JsonNode roadmap = getJson("/api/roadmap", "de-DE");
        assertThat(roadmap.at("/steps/0/title").asText()).isEqualTo("Python");
        assertThat(roadmap.at("/localization/language").asText()).isEqualTo("en");
    }

    @Test
    void aPartialTranslationNeverGivesAnEmptyOrFailedResponse() throws Exception {
        MvcResult result = mvc.perform(get("/api/courses/python-basics").cookie(session)
                        .header(HttpHeaders.ACCEPT_LANGUAGE, "fr"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_LANGUAGE, "fr"))
                .andExpect(header().string(LocalizationResponseAdvice.FALLBACK_HEADER, "true"))
                .andReturn();
        JsonNode course = json.readTree(result.getResponse().getContentAsString());
        assertThat(course.get("title").asText()).isEqualTo("Python : les bases"); // titre en français
        assertThat(course.get("sections")).isNotEmpty().allSatisfy(s -> {   // sections absentes en français
            assertThat(s.get("title").asText()).isNotBlank();
            assertThat(s.get("markdown").asText()).isNotBlank();
        });
        assertThat(course.get("lessonSummary")).isNotEmpty();
        assertThat(fallbackFields(course)).contains("course:python-basics.section:1.title",
                "course:python-basics.section:1.markdown", "course:python-basics.lessonSummary[0]")
                .doesNotContain("course:python-basics.title");

        JsonNode takeaways = getJson("/api/courses/python-basics/takeaways", "fr");
        assertThat(takeaways.get("title").asText()).isEqualTo("Python : les bases");
        assertThat(takeaways.at("/sections/0/keyTakeaways")).isNotEmpty();

        JsonNode questionnaire = getJson("/api/placement/questionnaire", "fr");
        assertThat(questionnaire.get("questions")).isNotEmpty()
                .allSatisfy(q -> assertThat(q.get("prompt").asText()).isNotBlank());
        assertThat(questionnaire.at("/localization/fallback").asBoolean()).isTrue();
    }

    @Test
    void requestsThatServeNoContentCarryNoLocalizationReport() throws Exception {
        JsonNode me = getJson("/api/me", "fr");
        assertThat(me.has("localization")).isFalse();
    }
}
