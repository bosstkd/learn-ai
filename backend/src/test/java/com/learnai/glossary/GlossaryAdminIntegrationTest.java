package com.learnai.glossary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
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
import java.util.List;
import java.util.Map;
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
import org.springframework.test.web.servlet.ResultActions;

/**
 * Story #145 : glossaire modifiable EN LIGNE (collection {@code glossary_terms}) : ajout, modification d'un terme
 * livré (la base fait foi) puis retour au fichier, retrait d'un terme ajouté ; validation ; réservé aux admins ;
 * terme ajouté servi par le glossaire, les cours et les flashcards.
 */
@SpringBootTest(properties = {"app.admin.emails=glossary-admin@example.com", "app.glossary.cache-ttl=PT0S"})
@AutoConfigureMockMvc
class GlossaryAdminIntegrationTest {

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
    private GlossaryCatalog catalog;

    private Cookie admin;
    private Cookie learner;

    @BeforeEach
    void setUp() throws Exception {
        users.deleteAll();
        mongo.remove(new Query(), GlossaryTermEdit.class);
        catalog.evict();
        admin = Sessions.cookie(Sessions.token(Accounts.register(mvc, mailer, "glossary-admin@example.com",
                "secret123456")));
        learner = Sessions.cookie(Sessions.token(Accounts.register(mvc, mailer, "glossary-learner@example.com",
                "secret123456")));
    }

    @AfterEach
    void restore() {
        mongo.remove(new Query(), GlossaryTermEdit.class);
        catalog.evict();
    }

    private static Map<String, Object> term(List<String> en, List<String> fr, String defEn, String defFr) {
        Map<String, Object> body = new java.util.HashMap<>();
        body.put("englishForms", en);
        body.put("frenchForms", fr);
        body.put("definitionEn", defEn);
        body.put("definitionFr", defFr);
        return body;
    }

    private ResultActions send(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request,
                               Cookie who, Object body) throws Exception {
        return mvc.perform(request.cookie(who).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body)));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    @Test
    void anAdminAddsATermServedEverywhereThenRemovesIt() throws Exception {
        send(post("/api/admin/glossary"), admin, term(List.of(" Perplexity "), List.of("perplexité"),
                "A measure of how surprised a language model is by a text.", "Mesure de la surprise d'un modèle."))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value("perplexity"))
                .andExpect(jsonPath("$.term").value("Perplexity"))
                .andExpect(jsonPath("$.origin").value("ONLINE"))
                .andExpect(jsonPath("$.shipped").value(false))
                .andExpect(jsonPath("$.updatedAt").isNotEmpty());

        mvc.perform(get("/api/glossary/perplexity").cookie(learner).header(ContentLanguage.HEADER, "fr"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.frenchTerm").value("perplexité"))
                .andExpect(jsonPath("$.definition").value("Mesure de la surprise d'un modèle."));
        JsonNode list = body(mvc.perform(get("/api/admin/glossary").cookie(admin)).andExpect(status().isOk()));
        assertThat(list.get("total").asInt()).isEqualTo(catalog.shipped().entries().size() + 1);
        // L'apprenant peut en faire une flashcard.
        send(post("/api/glossary/flashcards"), learner, Map.of("term", "perplexity")).andExpect(status().isCreated());
        // Doublon refusé, puis retrait.
        send(post("/api/admin/glossary"), admin, term(List.of("perplexity"), List.of("perplexité"), "Again.", null))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("GLOSSARY_INVALID_TERM"))
                .andExpect(jsonPath("$.fieldCodes.englishForms").value("GLOSSARY_TERM_EXISTS"));
        mvc.perform(delete("/api/admin/glossary/perplexity").cookie(admin)).andExpect(status().isNoContent());
        mvc.perform(get("/api/glossary/perplexity").cookie(learner)).andExpect(status().isNotFound());
        assertThat(mongo.findAll(GlossaryTermEdit.class)).isEmpty();
    }

    @Test
    void aShippedTermIsEditedOnlineThenRevertedToTheFile() throws Exception {
        Glossary.Entry token = catalog.shipped().find("token").orElseThrow();
        send(put("/api/admin/glossary/token"), admin, term(token.englishForms(), token.frenchForms(),
                "A small unit of text read by a language model.", null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.origin").value("EDITED"))
                .andExpect(jsonPath("$.shipped").value(true));
        mvc.perform(get("/api/glossary/token").cookie(learner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.definition").value("A small unit of text read by a language model."));
        assertThat(catalog.shipped().find("token").orElseThrow().definition().en())
                .as("fichier livré jamais modifié").isEqualTo(token.definition().en());

        send(put("/api/admin/glossary/token"), admin, term(List.of("tokens2"), List.of("jeton"), "Renamed.", null))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldCodes.englishForms").value("GLOSSARY_TERM_RENAMED"));

        mvc.perform(delete("/api/admin/glossary/token").cookie(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.origin").value("FILE"))
                .andExpect(jsonPath("$.definitionEn").value(token.definition().en()));
        mvc.perform(delete("/api/admin/glossary/token").cookie(admin)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("GLOSSARY_SHIPPED_TERM"));
        mvc.perform(delete("/api/admin/glossary/no-such-term").cookie(admin)).andExpect(status().isNotFound());
        send(put("/api/admin/glossary/no-such-term"), admin, term(List.of("no such term"), List.of("x"), "X.", null))
                .andExpect(status().isNotFound());
    }

    @Test
    void invalidInputIsRefusedFieldByField() throws Exception {
        send(post("/api/admin/glossary"), admin, term(List.of(), List.of(), " ", "x".repeat(601)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldCodes.englishForms").value("FIELD_REQUIRED"))
                .andExpect(jsonPath("$.fieldCodes.frenchForms").value("FIELD_REQUIRED"))
                .andExpect(jsonPath("$.fieldCodes.definitionEn").value("FIELD_REQUIRED"))
                .andExpect(jsonPath("$.fieldCodes.definitionFr").value("GLOSSARY_DEFINITION_TOO_LONG"))
                .andExpect(jsonPath("$.fieldParams.definitionFr.max").value(Glossary.MAX_DEFINITION_LENGTH));
        send(post("/api/admin/glossary"), admin, term(List.of("perplexity", "tokens"), List.of("perplexité"), "A.", null))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldCodes.englishForms").value("GLOSSARY_FORM_USED"));
        assertThat(mongo.findAll(GlossaryTermEdit.class)).isEmpty();
    }

    @Test
    void onlyAdminsManageTheGlossary() throws Exception {
        mvc.perform(get("/api/admin/glossary").cookie(learner)).andExpect(status().isForbidden());
        send(post("/api/admin/glossary"), learner, term(List.of("tensor"), List.of("tenseur"), "A.", null))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/api/admin/glossary/token").cookie(learner)).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/glossary")).andExpect(status().isUnauthorized());
    }
}
