package com.learnai.content;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.course.CourseContent;
import com.learnai.course.CourseContentRepository;
import com.learnai.course.CourseContentSeeder;
import com.learnai.exam.ExamQuestion;
import com.learnai.exam.ExamQuestionRepository;
import com.learnai.flashcard.Flashcard;
import com.learnai.flashcard.FlashcardRepository;
import com.learnai.flashcard.FlashcardSeeder;
import com.learnai.flashcard.OnlineFlashcard;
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
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Story #30 : gestion du contenu pédagogique par un administrateur : étapes, cours (création, modification,
 * publication, dépublication, aperçu Markdown), examens et flashcards ; règle « pas de publication sans examen » ;
 * un cours non publié reste invisible des apprenants ; endpoints réservés au rôle ADMIN ; le chargement des fichiers
 * au démarrage respecte ce qui a été modifié en ligne.
 */
@SpringBootTest(properties = "app.admin.emails=Admin@Example.com, other@example.com")
@AutoConfigureMockMvc
class ContentAdminIntegrationTest {

    private static final String STEP = "online-step";
    private static final String COURSE = "online-course";

    static final String MARKDOWN = """
            ## What a vector database stores

            A vector database stores embeddings and finds the nearest ones to a query vector.

            ### Key takeaways

            - Embeddings are vectors of numbers.
            - Similar meanings give nearby vectors.
            - The database returns the nearest neighbours.

            ## Choosing an index

            An index trades a little accuracy for a lot of speed on large collections.

            ### Key takeaways

            - Exact search compares every vector.
            - Approximate indexes are much faster.
            - Measure recall before choosing one.
            """;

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
    private FlashcardRepository flashcards;
    @Autowired
    private FlashcardSeeder flashcardSeeder;
    @Autowired
    private RoadmapSeeder roadmapSeeder;
    @Autowired
    private CourseContentSeeder contentSeeder;
    @Autowired
    private MongoTemplate mongo;

    private Cookie admin;
    private Cookie learner;

    @BeforeEach
    void setUp() throws Exception {
        users.deleteAll();
        admin = Sessions.cookie(Sessions.token(Accounts.register(mvc, mailer, "admin@example.com", "secret123456")));
        learner = Sessions.cookie(Sessions.token(Accounts.register(mvc, mailer, "learner@example.com",
                "secret123456")));
    }

    /** Rétablit le contenu des fichiers : rien de ce qui a été créé ou modifié en ligne ne reste. */
    @AfterEach
    void restoreContent() throws Exception {
        List<String> created = courses.findAll().stream().filter(Course::isCreatedOnline).map(Course::getId).toList();
        questions.deleteAll(questions.findAll().stream().filter(q -> created.contains(q.courseId())).toList());
        mongo.remove(new Query(), OnlineFlashcard.class);
        courses.deleteAll(courses.findAll().stream().filter(Course::isEditedOnline).toList());
        steps.deleteAll(steps.findAll().stream().filter(Step::isEditedOnline).toList());
        contents.deleteAll(contents.findAll().stream().filter(CourseContent::isEditedOnline).toList());
        roadmapSeeder.load(roadmapSeeder.readDefault());
        contentSeeder.load(contentSeeder.readDefault());
        flashcardSeeder.load();
    }

    private MockHttpServletRequestBuilder withJson(MockHttpServletRequestBuilder request, Object body)
            throws Exception {
        return request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
    }

    private JsonNode body(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString());
    }

    private List<String> learnerCourseIds() throws Exception {
        JsonNode roadmap = body(mvc.perform(get("/api/roadmap").cookie(learner)).andExpect(status().isOk()).andReturn());
        List<String> ids = new ArrayList<>();
        roadmap.get("steps").forEach(s -> s.get("courses").forEach(c -> ids.add(c.get("id").asText())));
        return ids;
    }

    private List<String> learnerStepIds() throws Exception {
        JsonNode roadmap = body(mvc.perform(get("/api/roadmap").cookie(learner)).andReturn());
        List<String> ids = new ArrayList<>();
        roadmap.get("steps").forEach(s -> ids.add(s.get("id").asText()));
        return ids;
    }

    static List<Map<String, Object>> examQuestions() {
        List<Map<String, Object>> list = new ArrayList<>();
        for (int i = 1; i <= 3; i++) {
            list.add(Map.of("id", "q" + i, "prompt", "Question number " + i + "?",
                    "options", List.of(Map.of("id", "a", "label", "Answer A" + i), Map.of("id", "b", "label", "B" + i)),
                    "correctOptionId", "a", "explanation", "Because of reason " + i + ".", "section", 1));
        }
        list.add(Map.of("id", "tf", "type", "TRUE_FALSE", "prompt", "Approximate indexes are faster.",
                "correctOptionId", "true", "explanation", "They skip most comparisons.", "section", 2));
        list.add(Map.of("id", "sa", "type", "SHORT_ANSWER", "prompt", "What do embeddings consist of?",
                "acceptedAnswers", List.of("numbers"), "explanation", "Vectors of numbers.", "section", 1));
        return list;
    }

    @Test
    void onlyAdministratorsReachTheContentAdministration() throws Exception {
        for (String url : List.of("/api/admin/courses", "/api/admin/courses/python-basics",
                "/api/admin/exams/courses/python-basics", "/api/admin/flashcards?courseId=python-basics")) {
            mvc.perform(get(url)).andExpect(status().isUnauthorized());
            mvc.perform(get(url).cookie(learner)).andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.message").value("Access denied."));
            mvc.perform(get(url).cookie(admin)).andExpect(status().isOk());
        }
        mvc.perform(withJson(post("/api/admin/courses"), Map.of("id", "x")).cookie(learner))
                .andExpect(status().isForbidden());
        mvc.perform(withJson(post("/api/admin/steps"), Map.of("id", "x")).cookie(learner))
                .andExpect(status().isForbidden());
        mvc.perform(withJson(post("/api/admin/courses/python-basics/publish"), Map.of()).cookie(learner))
                .andExpect(status().isForbidden());
        mvc.perform(withJson(post("/api/admin/flashcards"), Map.of()).cookie(learner))
                .andExpect(status().isForbidden());
        assertThat(courses.findById("python-basics").orElseThrow().isEditedOnline()).isFalse();
    }

    @Test
    void aCourseIsCreatedHiddenThenPublishedOnlyWithItsExam() throws Exception {
        // étape créée en ligne, sans prérequis : masquée tant qu'elle n'a aucun cours publié
        mvc.perform(withJson(post("/api/admin/steps"), Map.of("id", STEP, "title", "Vector search",
                        "description", "Search by meaning.", "prerequisites", List.of())).cookie(admin))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.createdOnline").value(true));
        assertThat(learnerStepIds()).doesNotContain(STEP);

        // aperçu sans écriture
        JsonNode preview = body(mvc.perform(withJson(post("/api/admin/courses/preview"), Map.of("markdown", MARKDOWN))
                .cookie(admin)).andExpect(status().isOk()).andReturn());
        assertThat(preview.get("sections")).hasSize(2);
        assertThat(preview.at("/sections/0/title").asText()).isEqualTo("What a vector database stores");
        assertThat(preview.at("/sections/1/keyTakeaways")).hasSize(3);
        assertThat(preview.at("/sections/0/markdown").asText()).doesNotContain("Key takeaways");
        mvc.perform(withJson(post("/api/admin/courses/preview"), Map.of("markdown", "No section here.")).cookie(admin))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.markdown").exists());
        assertThat(courses.existsById("preview")).isFalse();

        // création : non publiée, invisible des apprenants (roadmap, cours, examen)
        mvc.perform(withJson(post("/api/admin/courses"), Map.of("id", COURSE, "stepId", STEP,
                        "title", "Vector databases", "summary", "Store and search embeddings.", "markdown", MARKDOWN))
                        .cookie(admin))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.published").value(false))
                .andExpect(jsonPath("$.hasExam").value(false))
                .andExpect(jsonPath("$.publicationBlockers[0]").value("A course cannot be published without an exam."));
        assertThat(learnerCourseIds()).doesNotContain(COURSE);
        mvc.perform(get("/api/courses/" + COURSE).cookie(learner)).andExpect(status().isNotFound());
        mvc.perform(get("/api/exams/" + COURSE).cookie(learner)).andExpect(status().isNotFound());

        // pas de publication sans examen
        mvc.perform(post("/api/admin/courses/" + COURSE + "/publish").cookie(admin))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("A course cannot be published without an exam."))
                .andExpect(jsonPath("$.errors.exam").exists());
        assertThat(courses.findById(COURSE).orElseThrow().isPublished()).isFalse();

        // examen : banque incohérente refusée, puis créée
        JsonNode bank = body(mvc.perform(get("/api/admin/exams/courses/" + COURSE).cookie(admin))
                .andExpect(status().isOk()).andReturn());
        assertThat(bank.get("questions")).isEmpty();
        assertThat(bank.get("valid").asBoolean()).isFalse();
        String fingerprint = bank.get("fingerprint").asText();
        mvc.perform(withJson(put("/api/admin/exams/courses/" + COURSE),
                        Map.of("fingerprint", fingerprint, "questions", examQuestions().subList(0, 2))).cookie(admin))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.questions").exists());
        bank = body(mvc.perform(withJson(put("/api/admin/exams/courses/" + COURSE),
                        Map.of("fingerprint", fingerprint, "questions", examQuestions())).cookie(admin))
                .andExpect(status().isOk()).andReturn());
        assertThat(bank.get("valid").asBoolean()).isTrue();
        assertThat(bank.get("questions")).hasSize(5);
        assertThat(questions.findByCourseIdOrderByPositionAsc(COURSE)).extracting(ExamQuestion::sourceSha256)
                .containsOnlyNulls();
        // banque affichée périmée => 409
        mvc.perform(withJson(put("/api/admin/exams/courses/" + COURSE),
                        Map.of("fingerprint", fingerprint, "questions", examQuestions())).cookie(admin))
                .andExpect(status().isConflict());

        // publication : visible et accessible
        mvc.perform(post("/api/admin/courses/" + COURSE + "/publish").cookie(admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.published").value(true));
        assertThat(learnerStepIds()).contains(STEP);
        assertThat(learnerCourseIds()).contains(COURSE);
        mvc.perform(get("/api/courses/" + COURSE).cookie(learner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Vector databases"))
                .andExpect(jsonPath("$.sections.length()").value(2));

        // un cours publié garde son examen ; ne se supprime pas
        mvc.perform(delete("/api/admin/exams/courses/" + COURSE).cookie(admin)).andExpect(status().isConflict());
        mvc.perform(delete("/api/admin/courses/" + COURSE).cookie(admin)).andExpect(status().isConflict());

        // modification du cours publié : le contenu change pour les apprenants
        mvc.perform(withJson(put("/api/admin/courses/" + COURSE), Map.of("stepId", STEP, "title", "Vector stores",
                        "summary", "Updated.", "markdown", MARKDOWN.replace("Choosing an index", "Picking an index")))
                        .cookie(admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.published").value(true));
        mvc.perform(get("/api/courses/" + COURSE).cookie(learner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Vector stores"))
                .andExpect(jsonPath("$.sections[1].title").value("Picking an index"));
        mvc.perform(withJson(put("/api/admin/courses/" + COURSE), Map.of("stepId", STEP, "title", "",
                        "markdown", "## Empty")).cookie(admin))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.title").exists());

        // dépublication : invisible à nouveau, puis suppression complète
        mvc.perform(post("/api/admin/courses/" + COURSE + "/unpublish").cookie(admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.published").value(false));
        assertThat(learnerCourseIds()).doesNotContain(COURSE);
        assertThat(learnerStepIds()).doesNotContain(STEP);
        mvc.perform(get("/api/courses/" + COURSE).cookie(learner)).andExpect(status().isNotFound());
        mvc.perform(delete("/api/admin/steps/" + STEP).cookie(admin)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Move or delete the courses of this step first."));
        mvc.perform(delete("/api/admin/courses/" + COURSE).cookie(admin)).andExpect(status().isNoContent());
        assertThat(courses.existsById(COURSE)).isFalse();
        assertThat(contents.existsById(COURSE)).isFalse();
        assertThat(questions.findByCourseIdOrderByPositionAsc(COURSE)).isEmpty();
        mvc.perform(delete("/api/admin/steps/" + STEP).cookie(admin)).andExpect(status().isNoContent());
        assertThat(steps.existsById(STEP)).isFalse();
    }

    @Test
    void invalidCoursesAndStepsAreRefused() throws Exception {
        mvc.perform(withJson(post("/api/admin/courses"), Map.of("id", "python-basics", "stepId", "nope",
                        "title", "T", "markdown", MARKDOWN)).cookie(admin))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid course."))
                .andExpect(jsonPath("$.errors.id").value("This id is already used."))
                .andExpect(jsonPath("$.errors.stepId").exists());
        mvc.perform(withJson(post("/api/admin/courses"), Map.of("id", COURSE, "stepId", "python",
                        "title", "T", "markdown", "## Only a title\n\nText without takeaways.\n")).cookie(admin))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.markdown").exists());
        assertThat(courses.existsById(COURSE)).isFalse();
        // prérequis : seulement des étapes antérieures
        mvc.perform(withJson(post("/api/admin/steps"), Map.of("id", STEP, "title", "S",
                        "prerequisites", List.of("no-such-step"))).cookie(admin))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.prerequisites").exists());
        mvc.perform(withJson(put("/api/admin/steps/python"), Map.of("title", "Python",
                        "prerequisites", List.of("python"))).cookie(admin))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.prerequisites").exists());
        mvc.perform(delete("/api/admin/steps/python").cookie(admin)).andExpect(status().isConflict());
        mvc.perform(delete("/api/admin/courses/python-basics").cookie(admin)).andExpect(status().isConflict());
        mvc.perform(get("/api/admin/courses/nope").cookie(admin)).andExpect(status().isNotFound());
    }

    @Test
    void aSeededCourseEditedOnlineIsKeptByTheSeedersAndCanBeUnpublished() throws Exception {
        JsonNode detail = body(mvc.perform(get("/api/admin/courses/python-basics").cookie(admin))
                .andExpect(status().isOk()).andReturn());
        assertThat(detail.get("published").asBoolean()).isTrue();
        assertThat(detail.get("markdown").asText()).startsWith(contents.findById("python-basics").orElseThrow().source());
        assertThat(detail.get("hasExam").asBoolean()).isTrue();
        String markdown = detail.get("markdown").asText().replaceFirst("## ([^\\n]+)", "## $1 (edited)");
        mvc.perform(withJson(put("/api/admin/courses/python-basics"), Map.of("stepId", detail.get("stepId").asText(),
                        "title", "Python basics (edited)", "summary", detail.get("summary").asText(),
                        "markdown", markdown)).cookie(admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.editedOnline").value(true));

        // redémarrage : les fichiers ne remplacent pas ce qui a été modifié en ligne
        roadmapSeeder.load(roadmapSeeder.readDefault());
        contentSeeder.load(contentSeeder.readDefault());
        assertThat(courses.findById("python-basics").orElseThrow().getTitle()).isEqualTo("Python basics (edited)");
        assertThat(contents.findById("python-basics").orElseThrow().getSections().get(0).title()).endsWith("(edited)");

        // dépublication d'un cours des fichiers : invisible, conservée au redémarrage
        mvc.perform(post("/api/admin/courses/python-basics/unpublish").cookie(admin)).andExpect(status().isOk());
        roadmapSeeder.load(roadmapSeeder.readDefault());
        assertThat(learnerCourseIds()).doesNotContain("python-basics").isNotEmpty();
        mvc.perform(get("/api/courses/python-basics").cookie(learner)).andExpect(status().isNotFound());
        JsonNode structure = body(mvc.perform(get("/api/admin/courses").cookie(admin)).andReturn());
        assertThat(structure.at("/steps/0/courses/0/id").asText()).isEqualTo("python-basics");
        assertThat(structure.at("/steps/0/courses/0/published").asBoolean()).isFalse();
        mvc.perform(post("/api/admin/courses/python-basics/publish").cookie(admin)).andExpect(status().isOk());
        assertThat(learnerCourseIds()).contains("python-basics");
    }

    @Test
    void flashcardsOfACourseAreManagedOnline() throws Exception {
        String course = "python-basics";
        mvc.perform(withJson(post("/api/admin/flashcards"), Map.of("courseId", course, "id", "slicing",
                        "front", "What does `s[::-1]` return?", "back", "The reversed sequence.")).cookie(admin))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.flashcardId").value(course + ":online-slicing"));
        Flashcard served = flashcards.findById(Flashcard.onlineIdOf(course, "slicing")).orElseThrow();
        assertThat(served.active()).isTrue();
        assertThat(served.back()).isEqualTo("The reversed sequence.");

        mvc.perform(withJson(post("/api/admin/flashcards"), Map.of("courseId", course,
                        "front", "what does `s[::-1]` return?", "back", "x")).cookie(admin))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.front").exists());
        mvc.perform(withJson(post("/api/admin/flashcards"), Map.of("courseId", "nope", "front", "F", "back", "B"))
                        .cookie(admin))
                .andExpect(status().isNotFound());

        mvc.perform(withJson(put("/api/admin/flashcards/" + course + "/slicing"),
                        Map.of("front", "What does `s[::-1]` give?", "back", "A reversed copy.",
                                "explanation", "A negative step walks backwards.")).cookie(admin))
                .andExpect(status().isOk());
        assertThat(flashcards.findById(Flashcard.onlineIdOf(course, "slicing")).orElseThrow().back())
                .isEqualTo("A reversed copy.");

        JsonNode deck = body(mvc.perform(get("/api/admin/flashcards?courseId=" + course).cookie(admin))
                .andExpect(status().isOk()).andReturn());
        assertThat(deck.at("/cards/0/source").asText()).isEqualTo("ONLINE");
        assertThat(deck.at("/cards/0/editable").asBoolean()).isTrue();
        List<String> sources = new ArrayList<>();
        deck.get("cards").forEach(c -> sources.add(c.get("source").asText()));
        assertThat(sources).contains("EXAM").containsOnlyOnce("ONLINE");

        mvc.perform(delete("/api/admin/flashcards/" + course + "/slicing").cookie(admin))
                .andExpect(status().isNoContent());
        assertThat(flashcards.findById(Flashcard.onlineIdOf(course, "slicing")).orElseThrow().active()).isFalse();
        assertThat(mongo.exists(Query.query(Criteria.where("courseId").is(course)), OnlineFlashcard.class)).isFalse();
        mvc.perform(delete("/api/admin/flashcards/" + course + "/slicing").cookie(admin))
                .andExpect(status().isNotFound());
    }
}
