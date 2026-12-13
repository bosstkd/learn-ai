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
        mongo.remove(new Query(), GlossaryTermReview.class);
        catalog.evict();
        admin = Sessions.cookie(Sessions.token(Accounts.register(mvc, mailer, "glossary-admin@example.com",
                "secret123456")));
        learner = Sessions.cookie(Sessions.token(Accounts.register(mvc, mailer, "glossary-learner@example.com",
                "secret123456")));
    }

    @AfterEach
    void restore() {
        mongo.remove(new Query(), GlossaryTermEdit.class);
        mongo.remove(new Query(), GlossaryTermReview.class);
        catalog.setRequireReview(false);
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

    /** Story #47 : une définition saisie en ligne reste en anglais simple (B1), comme les définitions livrées. */
    @Test
    void storyFortySevenAnOnlineDefinitionMustStayInPlainEnglish() throws Exception {
        JsonNode refused = body(send(post("/api/admin/glossary"), admin, term(List.of("perplexity"),
                List.of("perplexité"), "A probabilistic characterisation of the heterogeneous uncertainty of a model,"
                        + " thereby quantifying its predictive capability.", null))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("GLOSSARY_INVALID_TERM"))
                .andExpect(jsonPath("$.fieldCodes.definitionEn").value("GLOSSARY_DEFINITION_NOT_PLAIN")));
        assertThat(refused.at("/fieldParams/definitionEn/detail").asText())
                .contains("too many long words").contains("formal words: thereby");
        assertThat(mongo.findAll(GlossaryTermEdit.class)).isEmpty();
        send(post("/api/admin/glossary"), admin, term(List.of("perplexity"), List.of("perplexité"),
                "A number that shows how surprised a language model is by a text. Lower is better.", null))
                .andExpect(status().isCreated());
        // Saisie antérieure au contrôle : problème signalé dans la liste.
        mongo.save(new GlossaryTermEdit("perplexity", List.of("perplexity"), List.of("perplexité"),
                "A number, e.g. a score, that shows how surprised a model is.", null, java.time.Instant.now(), "old"));
        JsonNode list = body(mvc.perform(get("/api/admin/glossary").cookie(admin)).andExpect(status().isOk()));
        assertThat(find(list, "perplexity").get("languageIssues").toString()).contains("e.g.");
    }

    /** Story #148 : une définition saisie en ligne passe le même contrôle d'anglais que les définitions livrées. */
    @Test
    void anOnlineDefinitionMustBeInCorrectBritishEnglish() throws Exception {
        JsonNode refused = body(send(post("/api/admin/glossary"), admin, term(List.of("perplexity"),
                List.of("perplexité"), "A measure that tells how a model can recieve a text, normalise it and normalize it.", null))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("GLOSSARY_INVALID_TERM"))
                .andExpect(jsonPath("$.fieldCodes.definitionEn").value("GLOSSARY_DEFINITION_NOT_ENGLISH")));
        assertThat(refused.at("/fieldParams/definitionEn/detail").asText()).contains("definition of perplexity");
        send(post("/api/admin/glossary"), admin, term(List.of("perplexity"), List.of("perplexité"),
                "Une mesure de la surprise du modèle pour un texte donné.", null))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldCodes.definitionEn").value("GLOSSARY_DEFINITION_NOT_ENGLISH"));
        // Modification d'un terme livré : même contrôle.
        Glossary.Entry token = catalog.shipped().find("token").orElseThrow();
        send(put("/api/admin/glossary/token"), admin, term(token.englishForms(), token.frenchForms(),
                "A small piece of text that a model can analyze and analyse.", null))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldCodes.definitionEn").value("GLOSSARY_DEFINITION_NOT_ENGLISH"));
        assertThat(mongo.findAll(GlossaryTermEdit.class)).isEmpty();
        // Saisie antérieure au contrôle (écrite en base directement) : problèmes signalés dans la liste.
        mongo.save(new GlossaryTermEdit("perplexity", List.of("perplexity"), List.of("perplexité"),
                "A measure of how a model can recieve a text.", null, java.time.Instant.now(), "old"));
        JsonNode list = body(mvc.perform(get("/api/admin/glossary").cookie(admin)).andExpect(status().isOk()));
        JsonNode perplexity = find(list, "perplexity");
        assertThat(perplexity.get("languageIssues")).isNotEmpty();
        assertThat(find(list, "token").get("languageIssues")).as("terme livré : contrôlé par GlossaryTest").isEmpty();
    }

    /**
     * Story #148 : une saisie en ligne attend une relecture humaine (pendant en base de l'unité glossary:definitions) ;
     * relecture périmée dès que la saisie change ; CONTENT_REQUIRE_HUMAN_REVIEW => non servie tant qu'elle n'est pas
     * relue (terme livré servi à la place).
     */
    @Test
    void onlineEntriesAreReviewedByAHumanAndOnlyServedOnceReviewedWhenRequired() throws Exception {
        Glossary.Entry token = catalog.shipped().find("token").orElseThrow();
        String edited = "A small unit of text, such as a word or a part of a word, read by a language model.";
        JsonNode written = body(send(put("/api/admin/glossary/token"), admin, term(token.englishForms(),
                token.frenchForms(), edited, null)).andExpect(status().isOk()));
        assertThat(written.get("reviewPending").asBoolean()).isTrue();
        String fingerprint = written.get("fingerprint").asText();
        assertThat(fingerprint).hasSize(64);
        JsonNode list = body(mvc.perform(get("/api/admin/glossary").cookie(admin)).andExpect(status().isOk()));
        assertThat(list.get("pendingReviews").asInt()).isEqualTo(1);
        assertThat(list.get("checklist").toString()).isEqualTo("[\"french\",\"meaning\",\"technical-terms\",\"english\"]");
        assertThat(find(list, "neural-network").get("reviewPending").asBoolean()).as("terme livré : registre").isFalse();
        assertThat(find(list, "neural-network").get("fingerprint").isNull()).isTrue();

        // Exigée : la saisie non relue n'est pas servie, le fichier l'est.
        catalog.setRequireReview(true);
        mvc.perform(get("/api/glossary/token").cookie(learner).header(ContentLanguage.HEADER, "en"))
                .andExpect(jsonPath("$.definition").value(token.definition().en()));
        list = body(mvc.perform(get("/api/admin/glossary").cookie(admin)).andExpect(status().isOk()));
        assertThat(list.get("reviewRequired").asBoolean()).isTrue();
        assertThat(find(list, "token").get("served").asBoolean()).isFalse();
        assertThat(find(list, "token").get("definitionEn").asText()).as("l'admin voit la saisie").isEqualTo(edited);

        Map<String, Object> all = Map.of("fingerprint", fingerprint,
                "checked", List.of("french", "meaning", "technical-terms", "english"));
        send(put("/api/admin/glossary/token/review"), admin, Map.of("fingerprint", fingerprint,
                "checked", List.of("french", "meaning"))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("GLOSSARY_REVIEW_INCOMPLETE"));
        send(put("/api/admin/glossary/token/review"), admin, Map.of("fingerprint", "0".repeat(64),
                "checked", all.get("checked"))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("GLOSSARY_REVIEW_STALE"));
        send(put("/api/admin/glossary/neural-network/review"), admin, all).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("GLOSSARY_REVIEW_SHIPPED_TERM"));
        send(put("/api/admin/glossary/unknown-term/review"), admin, all).andExpect(status().isNotFound());
        send(put("/api/admin/glossary/token/review"), learner, all).andExpect(status().isForbidden());
        JsonNode reviewed = body(send(put("/api/admin/glossary/token/review"), admin, all)
                .andExpect(status().isOk()));
        assertThat(reviewed.get("reviewPending").asBoolean()).isFalse();
        assertThat(reviewed.get("reviewedBy").asText()).isEqualTo("glossary-admin@example.com");
        assertThat(reviewed.get("served").asBoolean()).isTrue();
        mvc.perform(get("/api/glossary/token").cookie(learner).header(ContentLanguage.HEADER, "en"))
                .andExpect(jsonPath("$.definition").value(edited));

        // Saisie modifiée : relecture périmée, de nouveau non servie.
        send(put("/api/admin/glossary/token"), admin, term(token.englishForms(), token.frenchForms(),
                edited, "Petit morceau de texte lu par un modèle de langue.")).andExpect(status().isOk())
                .andExpect(jsonPath("$.reviewPending").value(true));
        mvc.perform(get("/api/glossary/token").cookie(learner).header(ContentLanguage.HEADER, "en"))
                .andExpect(jsonPath("$.definition").value(token.definition().en()));
        // Retour au fichier : relecture oubliée.
        mvc.perform(delete("/api/admin/glossary/token").cookie(admin)).andExpect(status().isOk());
        assertThat(mongo.findAll(GlossaryTermReview.class)).isEmpty();
    }

    private static JsonNode find(JsonNode list, String id) {
        for (JsonNode t : list.get("terms")) {
            if (t.get("id").asText().equals(id)) {
                return t;
            }
        }
        throw new AssertionError("absent: " + id);
    }
}
