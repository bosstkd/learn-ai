package com.learnai.content;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.learnai.course.CourseContent;
import com.learnai.course.CourseContentRepository;
import com.learnai.course.CourseContentSeeder;
import com.learnai.exam.ExamBank;
import com.learnai.exam.ExamBankSeeder;
import com.learnai.exam.ExamDefinition;
import com.learnai.exam.ExamMergeConflictRepository;
import com.learnai.exam.ExamQuestion;
import com.learnai.exam.ExamQuestionRepository;
import com.learnai.exam.ExamQuestionRevisionRepository;
import com.learnai.flashcard.Flashcard;
import com.learnai.flashcard.FlashcardRepository;
import com.learnai.flashcard.FlashcardSeeder;
import com.learnai.flashcard.OnlineFlashcard;
import com.learnai.i18n.ContentLanguage;
import com.learnai.roadmap.Course;
import com.learnai.roadmap.CourseRepository;
import com.learnai.roadmap.RoadmapSeeder;
import com.learnai.roadmap.Step;
import com.learnai.roadmap.StepRepository;
import com.learnai.support.Accounts;
import com.learnai.support.InMemoryMongo;
import com.learnai.support.RecordingMailer;
import com.learnai.support.Sessions;
import com.learnai.user.UserRepository;
import jakarta.servlet.http.Cookie;
import java.util.ArrayList;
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
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Story #131 : contenu LIVRÉ entièrement traduit (indicateur à 0 pour tous les cours publiés, aucune divergence,
 * réponses courtes acceptées en français), saisie bilingue en ligne (cours, étape, carte), publication possible avec
 * l'anglais seul et refusée sur divergence avec l'identifiant fautif, une seule variante modifiée = une seule
 * révision au journal et aucun avertissement {@code overwrittenEdits} à l'import suivant.
 */
@SpringBootTest(properties = "app.admin.emails=Admin@Example.com, other@example.com")
@AutoConfigureMockMvc
class BilingualContentAdminIntegrationTest {

    private static final String COURSE = "python-basics";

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
    private CourseRepository courses;
    @Autowired
    private StepRepository steps;
    @Autowired
    private CourseContentRepository contents;
    @Autowired
    private ExamQuestionRepository questions;
    @Autowired
    private ExamQuestionRevisionRepository revisions;
    @Autowired
    private ExamMergeConflictRepository conflicts;
    @Autowired
    private ExamBank bank;
    @Autowired
    private FlashcardRepository flashcards;
    @Autowired
    private FlashcardSeeder flashcardSeeder;
    @Autowired
    private RoadmapSeeder roadmapSeeder;
    @Autowired
    private CourseContentSeeder contentSeeder;
    @Autowired
    private ExamBankSeeder examSeeder;
    @Autowired
    private MongoTemplate mongo;

    private Cookie admin;

    @BeforeEach
    void setUp() throws Exception {
        users.deleteAll();
        admin = Sessions.cookie(Sessions.token(Accounts.register(mvc, mailer, "admin@example.com", "secret123456")));
    }

    @AfterEach
    void restoreContent() throws Exception {
        mongo.remove(new Query(), OnlineFlashcard.class);
        courses.deleteAll(courses.findAll().stream().filter(Course::isEditedOnline).toList());
        steps.deleteAll(steps.findAll().stream().filter(Step::isEditedOnline).toList());
        contents.deleteAll(contents.findAll().stream().filter(CourseContent::isEditedOnline).toList());
        questions.deleteAll();
        conflicts.deleteAll();
        roadmapSeeder.load(roadmapSeeder.readDefault());
        contentSeeder.load(contentSeeder.readDefault());
        examSeeder.load();
        flashcardSeeder.load();
    }

    private MockHttpServletRequestBuilder withJson(MockHttpServletRequestBuilder request, Object body)
            throws Exception {
        return request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
    }

    private JsonNode body(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode detail(String courseId) throws Exception {
        return body(mvc.perform(get("/api/admin/courses/" + courseId).cookie(admin)).andExpect(status().isOk())
                .andReturn());
    }

    @Test
    void everyShippedPublishedCourseIsFullyTranslatedWithoutDivergence() throws Exception {
        JsonNode structure = body(mvc.perform(get("/api/admin/courses").cookie(admin)).andExpect(status().isOk())
                .andReturn());
        List<String> published = new ArrayList<>();
        structure.get("steps").forEach(s -> {
            assertThat(s.get("titleFr").asText()).as("step %s", s.get("id")).isNotBlank();
            assertThat(s.get("descriptionFr").asText()).as("step %s", s.get("id")).isNotBlank();
            s.get("courses").forEach(c -> {
                if (c.get("published").asBoolean()) {
                    published.add(c.get("id").asText());
                    assertThat(c.get("missingTranslations").asInt()).as("course %s", c.get("id")).isZero();
                }
            });
        });
        assertThat(published).hasSize(25);
        for (String id : published) {
            JsonNode course = detail(id);
            assertThat(course.get("missingTranslations")).as(id).isEmpty();
            assertThat(course.get("titleFr").asText()).as(id).isNotBlank();
            assertThat(course.get("markdownFr").asText()).as(id).startsWith("# ");
            course.get("blockers").forEach(b -> assertThat(b.get("code").asText()).as(id)
                    .isNotEqualTo("CONTENT_TRANSLATION_INCONSISTENT"));
        }
    }

    @Test
    void everyShortAnswerOfTheShippedExamsAndRecallHasFrenchAcceptedAnswers() {
        int shortAnswers = 0;
        for (List<ExamDefinition.Question> exam : bank.all().values().stream().map(ExamDefinition::questions).toList()) {
            for (ExamDefinition.Question q : exam) {
                assertThat(q.fr()).as(q.id()).isNotNull();
                if (q.isShortAnswer()) {
                    shortAnswers++;
                    assertThat(q.fr().acceptedAnswers()).as(q.id()).isNotEmpty();
                    // la réponse française montrée est acceptée par la correction (accents et casse ignorés)
                    assertThat(q.accepts(q.fr().acceptedAnswers().get(0))).as(q.id()).isTrue();
                }
            }
        }
        assertThat(shortAnswers).isGreaterThanOrEqualTo(25 * 3);
    }

    @Test
    void theAuthoredFlashcardsAreServedInFrench() {
        List<Flashcard> authored = flashcards.findAll().stream()
                .filter(f -> f.questionId() == null && f.id().contains(":" + Flashcard.AUTHORED_PREFIX)).toList();
        assertThat(authored).hasSize(12);
        authored.forEach(f -> {
            assertThat(f.frontText().has(ContentLanguage.FR)).as(f.id()).isTrue();
            assertThat(f.backText().has(ContentLanguage.FR)).as(f.id()).isTrue();
        });
    }

    @Test
    void aCourseIsEditedInBothLanguagesAndStaysPublishableInEnglishOnly() throws Exception {
        mvc.perform(post("/api/admin/courses/" + COURSE + "/unpublish").cookie(admin)).andExpect(status().isOk());
        JsonNode before = detail(COURSE);
        // français retiré : signalé, jamais bloquant
        JsonNode englishOnly = body(mvc.perform(withJson(put("/api/admin/courses/" + COURSE), Map.of(
                        "stepId", "python", "title", before.get("title").asText(), "summary",
                        before.get("summary").asText(), "titleFr", "", "summaryFr", "", "markdownFr", ""))
                .cookie(admin)).andExpect(status().isOk()).andReturn());
        assertThat(englishOnly.get("titleFr").isNull()).isTrue();
        assertThat(englishOnly.get("markdownFr").isNull()).isTrue();
        assertThat(json.convertValue(englishOnly.get("missingTranslations"), List.class))
                .contains("course:" + COURSE + ".title", "course:" + COURSE + ".summary", "course:" + COURSE + ".content");
        mvc.perform(post("/api/admin/courses/" + COURSE + "/publish").cookie(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.published").value(true));

        // les deux langues, côte à côte : le français est servi aux apprenants
        String markdownFr = before.get("markdownFr").asText();
        JsonNode both = body(mvc.perform(withJson(put("/api/admin/courses/" + COURSE), Map.of(
                        "stepId", "python", "title", before.get("title").asText(), "summary",
                        before.get("summary").asText(), "titleFr", "Les bases de Python", "summaryFr", "Résumé.",
                        "markdownFr", markdownFr))
                .cookie(admin)).andExpect(status().isOk()).andReturn());
        assertThat(both.get("titleFr").asText()).isEqualTo("Les bases de Python");
        assertThat(both.get("markdownFr").asText()).isEqualTo(markdownFr);
        CourseContent content = contents.findById(COURSE).orElseThrow();
        assertThat(content.getSections().get(0).fr()).isNotNull();

        // anglais modifié seul (français absent de la requête) : le français est gardé
        JsonNode englishEdited = body(mvc.perform(withJson(put("/api/admin/courses/" + COURSE), Map.of(
                        "stepId", "python", "title", "Python basics, revised", "summary",
                        before.get("summary").asText(), "markdown", before.get("markdown").asText())).cookie(admin))
                .andExpect(status().isOk()).andReturn());
        assertThat(englishEdited.get("titleFr").asText()).isEqualTo("Les bases de Python");
        assertThat(englishEdited.get("markdownFr").asText()).isEqualTo(markdownFr);
    }

    @Test
    void publicationIsRefusedWhenTheFrenchVersionDivergesWithTheFaultyId() throws Exception {
        mvc.perform(post("/api/admin/courses/" + COURSE + "/unpublish").cookie(admin)).andExpect(status().isOk());
        JsonNode before = detail(COURSE);
        String divergent = before.get("markdownFr").asText().replaceFirst("(?s)\n## [^\n]*\n.*?(?=\n## )", "\n");
        JsonNode saved = body(mvc.perform(withJson(put("/api/admin/courses/" + COURSE), Map.of(
                        "stepId", "python", "title", before.get("title").asText(), "summary",
                        before.get("summary").asText(), "markdownFr", divergent))
                .cookie(admin)).andExpect(status().isOk()).andReturn());
        assertThat(saved.get("markdownFr").asText()).isEqualTo(divergent); // gardé, non servi
        assertThat(contents.findById(COURSE).orElseThrow().getSections().get(0).fr()).isNull();
        assertThat(saved.get("blockers").toString()).contains("CONTENT_TRANSLATION_INCONSISTENT");
        mvc.perform(post("/api/admin/courses/" + COURSE + "/publish").cookie(admin))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONTENT_TRANSLATION_INCONSISTENT"))
                .andExpect(jsonPath("$.errors.translation").exists())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("course:" + COURSE)));

        // un cours PUBLIÉ ne reçoit pas de variante divergente (elle ne serait pas servie)
        mvc.perform(withJson(put("/api/admin/courses/" + COURSE), Map.of("stepId", "python", "title",
                        before.get("title").asText(), "markdownFr", before.get("markdownFr").asText())).cookie(admin))
                .andExpect(status().isOk());
        mvc.perform(post("/api/admin/courses/" + COURSE + "/publish").cookie(admin)).andExpect(status().isOk());
        mvc.perform(withJson(put("/api/admin/courses/" + COURSE), Map.of("stepId", "python", "title",
                        before.get("title").asText(), "markdownFr", divergent)).cookie(admin))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.markdownFr").value(org.hamcrest.Matchers.containsString("course:" + COURSE)));
    }

    @Test
    void anExamQuestionWhoseFrenchVariantDivergesIsRefusedWithItsId() throws Exception {
        JsonNode view = body(mvc.perform(get("/api/admin/exams/courses/" + COURSE).cookie(admin)).andReturn());
        ArrayNode list = (ArrayNode) view.get("questions").deepCopy();
        ObjectNode choice = null;
        for (JsonNode q : list) {
            if (!q.has("type") || "CHOICE".equals(q.get("type").asText())) {
                choice = (ObjectNode) q;
                break;
            }
        }
        ((ArrayNode) choice.get("fr").get("options")).addObject().put("id", "zz").put("label", "Choix en trop");
        mvc.perform(withJson(put("/api/admin/exams/courses/" + COURSE),
                        Map.of("fingerprint", view.get("fingerprint").asText(), "questions", list)).cookie(admin))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.questions").value(org.hamcrest.Matchers.containsString(
                        choice.get("id").asText())));
    }

    @Test
    void changingOnlyTheFrenchVariantWritesOneRevisionAndNoFalseMergeAtTheNextImport() throws Exception {
        examSeeder.load();
        JsonNode view = body(mvc.perform(get("/api/admin/exams/courses/" + COURSE).cookie(admin)).andReturn());
        ArrayNode list = (ArrayNode) view.get("questions").deepCopy();
        ObjectNode first = (ObjectNode) list.get(0);
        String id = first.get("id").asText();
        String english = first.get("prompt").asText();
        ((ObjectNode) first.get("fr")).put("prompt", "Énoncé français corrigé en ligne ?");
        long revisionsBefore = revisions.count();

        mvc.perform(withJson(put("/api/admin/exams/courses/" + COURSE),
                        Map.of("fingerprint", view.get("fingerprint").asText(), "questions", list)).cookie(admin))
                .andExpect(status().isOk());
        assertThat(revisions.count()).as("one revision for one variant").isEqualTo(revisionsBefore + 1);
        ExamQuestion stored = questions.findById(ExamQuestion.idOf(COURSE, id)).orElseThrow();
        assertThat(stored.promptText().fr()).isEqualTo("Énoncé français corrigé en ligne ?");
        assertThat(stored.prompt()).isEqualTo(english);

        // redémarrage (fichier inchangé) : la modification en base est gardée, sans fusion ni avertissement
        examSeeder.load();
        ExamBankSeeder.Plan plan = examSeeder.lastPlan();
        assertThat(plan.overwrittenEdits()).isEmpty();
        assertThat(plan.conflicts()).isEmpty();
        assertThat(plan.write()).isEmpty();
        assertThat(conflicts.count()).isZero();
        assertThat(revisions.count()).isEqualTo(revisionsBefore + 1);
        assertThat(questions.findById(ExamQuestion.idOf(COURSE, id)).orElseThrow().promptText().fr())
                .isEqualTo("Énoncé français corrigé en ligne ?");
    }

    @Test
    void aStepAndAFlashcardAreEditedInBothLanguages() throws Exception {
        JsonNode step = body(mvc.perform(withJson(put("/api/admin/steps/python"), Map.of("title", "Python",
                        "description", "Learn Python.", "titleFr", "Python", "descriptionFr", "Apprenez Python."))
                .cookie(admin)).andExpect(status().isOk()).andReturn());
        assertThat(step.get("descriptionFr").asText()).isEqualTo("Apprenez Python.");
        assertThat(steps.findById("python").orElseThrow().getDescriptionText().fr()).isEqualTo("Apprenez Python.");
        // titre anglais modifié seul : le français est gardé
        mvc.perform(withJson(put("/api/admin/steps/python"), Map.of("title", "Python", "description",
                "Learn the Python language.")).cookie(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.descriptionFr").value("Apprenez Python."));

        mvc.perform(withJson(post("/api/admin/flashcards"), Map.of("courseId", COURSE, "id", "bilingual",
                        "front", "What is a list?", "back", "An ordered collection",
                        "frontFr", "Qu'est-ce qu'une liste ?", "backFr", "Une collection ordonnée")).cookie(admin))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.frontFr").value("Qu'est-ce qu'une liste ?"));
        Flashcard served = flashcards.findById(Flashcard.onlineIdOf(COURSE, "bilingual")).orElseThrow();
        assertThat(served.frontText().fr()).isEqualTo("Qu'est-ce qu'une liste ?");
        assertThat(served.backText().fr()).isEqualTo("Une collection ordonnée");
        assertThat(served.front()).isEqualTo("What is a list?");
        JsonNode course = detail(COURSE);
        // carte saisie dans les deux langues (sans explication) : rien ne manque
        assertThat(course.get("missingTranslations")).isEmpty();
    }
}
