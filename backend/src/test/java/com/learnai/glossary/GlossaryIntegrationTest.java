package com.learnai.glossary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.i18n.ContentLanguage;
import com.learnai.support.Accounts;
import com.learnai.support.InMemoryMongo;
import com.learnai.support.RecordingMailer;
import com.learnai.support.Sessions;
import com.learnai.user.UserRepository;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Story #140 : API du glossaire : recherche par terme anglais, définition dans la langue résolue (en-tête de langue
 * affichée > compte > anglais), 404 code stable, authentification exigée.
 */
@SpringBootTest
@AutoConfigureMockMvc
class GlossaryIntegrationTest {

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
    private GlossaryCatalog catalog;

    private Cookie session;

    @BeforeEach
    void setUp() throws Exception {
        users.deleteAll();
        session = Sessions.cookie(Sessions.token(Accounts.register(mvc, mailer, "glossary@example.com",
                "secret123456")));
    }

    private JsonNode read(MockHttpServletRequestBuilder request) throws Exception {
        return json.readTree(mvc.perform(request.cookie(session)).andExpect(status().isOk()).andReturn()
                .getResponse().getContentAsString());
    }

    @Test
    void aTermIsFoundByItsEnglishNameAndDefinedInTheResolvedLanguage() throws Exception {
        JsonNode en = read(get("/api/glossary").param("q", "Neural networks"));
        assertThat(en.at("/terms/0/term").asText()).isEqualTo("neural network");
        assertThat(en.at("/terms/0/frenchTerm").asText()).isEqualTo("réseau de neurones");
        assertThat(en.at("/terms/0/definition").asText()).startsWith("A model made of layers");
        assertThat(en.at("/localization/language").asText()).isEqualTo("en");

        JsonNode fr = read(get("/api/glossary").param("q", "Neural networks")
                .header(ContentLanguage.HEADER, "fr"));
        assertThat(fr.at("/terms/0/term").asText()).as("le terme anglais reste la référence")
                .isEqualTo("neural network");
        assertThat(fr.at("/terms/0/definition").asText()).startsWith("Modèle composé de couches");
        assertThat(fr.at("/localization/language").asText()).isEqualTo("fr");
        assertThat(fr.at("/localization/fallback").asBoolean()).isFalse();

        // sans en-tête : langue du compte
        mvc.perform(patch("/api/me/locale").cookie(session).contentType(MediaType.APPLICATION_JSON)
                .content("{\"locale\":\"fr\"}")).andExpect(status().isOk());
        JsonNode one = read(get("/api/glossary/gradient descent"));
        assertThat(one.get("definition").asText()).startsWith("Méthode d'optimisation");
        assertThat(one.get("id").asText()).isEqualTo("gradient-descent");
    }

    @Test
    void anEmptySearchListsTheGlossaryAndAnUnknownTermIsA404() throws Exception {
        JsonNode all = read(get("/api/glossary"));
        // story #142 : la liste de l'écran Glossaire = TOUT le glossaire (plus de limite à 50 sans recherche)
        assertThat(all.get("total").asInt()).isEqualTo(all.get("terms").size()).isEqualTo(61);
        JsonNode fr = read(get("/api/glossary").header(ContentLanguage.HEADER, "fr"));
        assertThat(fr.get("terms")).hasSize(61);
        assertThat(fr.at("/localization/fallback").asBoolean()).as("61 définitions traduites").isFalse();
        assertThat(read(get("/api/glossary").param("q", "zzz-unknown")).get("terms")).isEmpty();
        String body = mvc.perform(get("/api/glossary/quantum-banana").cookie(session))
                .andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString();
        assertThat(json.readTree(body).get("code").asText()).isEqualTo("GLOSSARY_TERM_NOT_FOUND");
        mvc.perform(get("/api/glossary")).andExpect(status().isUnauthorized());
    }

    /** Story #148 : un terme exclu d'une leçon n'est plus renvoyé à surligner, dans la langue visée seulement. */
    @Test
    void aTermExcludedFromALessonIsNotHighlightedThere() throws Exception {
        JsonNode before = read(get("/api/courses/python-basics").header(ContentLanguage.HEADER, "fr"));
        assertThat(before.get("glossary").size()).isPositive();
        String termId = before.at("/glossary/0/id").asText();
        String term = before.at("/glossary/0/term").asText();
        HighlightExclusions previous = catalog.highlightExclusions();
        try {
            catalog.useHighlightExclusions(HighlightExclusions.parse(
                    "python-basics | fr | " + term + " | used in another sense", catalog.shipped()));
            JsonNode fr = read(get("/api/courses/python-basics").header(ContentLanguage.HEADER, "fr"));
            assertThat(fr.get("glossary").findValuesAsText("id")).doesNotContain(termId)
                    .hasSize(before.get("glossary").size() - 1);
            JsonNode en = read(get("/api/courses/python-basics").header(ContentLanguage.HEADER, "en"));
            JsonNode enBefore = en; // leçon anglaise : exclusion « fr » sans effet
            catalog.useHighlightExclusions(HighlightExclusions.none());
            JsonNode enWithout = read(get("/api/courses/python-basics").header(ContentLanguage.HEADER, "en"));
            assertThat(enBefore.get("glossary").findValuesAsText("id"))
                    .isEqualTo(enWithout.get("glossary").findValuesAsText("id"));
        } finally {
            catalog.useHighlightExclusions(previous);
        }
    }
}
