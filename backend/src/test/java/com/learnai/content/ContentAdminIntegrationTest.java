package com.learnai.content;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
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
import com.learnai.course.OnlineCourseReview;
import com.learnai.course.OnlineCourseReviews;
import com.learnai.error.ErrorCode;
import com.learnai.exam.ExamBankChanged;
import com.learnai.exam.ExamBankSeeder;
import com.learnai.exam.ExamDefinition;
import com.learnai.exam.ExamQuestion;
import com.learnai.exam.ExamQuestionRemoval;
import com.learnai.exam.ExamQuestionRemovalRepository;
import com.learnai.exam.ExamQuestionRepository;
import com.learnai.flashcard.Flashcard;
import com.learnai.flashcard.FlashcardRepository;
import com.learnai.flashcard.FlashcardSeeder;
import com.learnai.flashcard.OnlineFlashcard;
import com.learnai.roadmap.Course;
import com.learnai.roadmap.CourseRepository;
import com.learnai.roadmap.RoadmapDefinition;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.test.util.ReflectionTestUtils;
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
            # Vector databases

            ### Lesson summary

            - A vector database stores embeddings.
            - It returns the nearest vectors to a query.
            - An index trades accuracy for speed.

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
    @Autowired
    private ExamBankSeeder examSeeder;
    @Autowired
    private ExamQuestionRemovalRepository removals;
    @Autowired
    private OnlineCourseReviews onlineReviews;
    @Autowired
    private OnlineReviewGuard guard;
    @Autowired
    private com.learnai.exam.ExamCatalog examCatalog;
    @Autowired
    private com.learnai.exam.ExamQuestionRevisionRepository revisions;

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
        removals.deleteAll();
        mongo.remove(new Query(), OnlineCourseReview.class);
        ReflectionTestUtils.setField(onlineReviews, "required", false);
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

    /** Banque publiable (story #57 : au moins {@link ExamDefinition#MIN_BANK_SIZE} questions) : choix, vrai/faux, réponse courte. */
    static List<Map<String, Object>> examQuestions() {
        List<Map<String, Object>> list = new ArrayList<>();
        for (int i = 1; i <= ExamDefinition.MIN_BANK_SIZE - 2; i++) {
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

    /**
     * Story #45 (critères d'acceptation) : seul un ADMIN administre ; une leçon s'enregistre en brouillon (non publiée,
     * invisible, modifiable) puis se publie ; un module (étape) n'apparaît aux apprenants qu'avec un cours publié, donc
     * avec au moins 10 questions d'examen : le seuil de publication {@link ExamDefinition#MIN_BANK_SIZE} (story #57)
     * est plus strict que 10, une banque de 10 questions ne suffit pas.
     */
    @Test
    void storyFortyFiveDraftThenPublishAndAModuleNeedsAtLeastTenExamQuestions() throws Exception {
        assertThat(ExamDefinition.MIN_BANK_SIZE).isGreaterThanOrEqualTo(10);

        // un apprenant ne crée ni module ni leçon
        mvc.perform(withJson(post("/api/admin/steps"), Map.of("id", STEP, "title", "Vector search",
                "prerequisites", List.of())).cookie(learner)).andExpect(status().isForbidden());
        assertThat(steps.existsById(STEP)).isFalse();

        mvc.perform(withJson(post("/api/admin/steps"), Map.of("id", STEP, "title", "Vector search",
                        "description", "Search by meaning.", "prerequisites", List.of())).cookie(admin))
                .andExpect(status().isCreated());
        // brouillon : enregistré, non publié, puis modifié sans être publié
        mvc.perform(withJson(post("/api/admin/courses"), Map.of("id", COURSE, "stepId", STEP,
                        "title", "Vector databases", "summary", "Draft.", "markdown", MARKDOWN)).cookie(admin))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.published").value(false));
        mvc.perform(withJson(put("/api/admin/courses/" + COURSE), Map.of("stepId", STEP, "title", "Vector stores",
                        "summary", "Second draft.", "markdown", MARKDOWN)).cookie(admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.published").value(false))
                .andExpect(jsonPath("$.title").value("Vector stores"));
        assertThat(learnerStepIds()).doesNotContain(STEP);
        mvc.perform(get("/api/courses/" + COURSE).cookie(learner)).andExpect(status().isNotFound());

        // 9 puis 10 questions : banque servie mais module non publiable
        String fingerprint = detailBank(COURSE).get("fingerprint").asText();
        for (int size : List.of(9, 10)) {
            List<Map<String, Object>> bank = new ArrayList<>(examQuestions().subList(0, size - 2));
            bank.addAll(examQuestions().subList(ExamDefinition.MIN_BANK_SIZE - 2, ExamDefinition.MIN_BANK_SIZE));
            fingerprint = body(mvc.perform(withJson(put("/api/admin/exams/courses/" + COURSE),
                            Map.of("fingerprint", fingerprint, "questions", bank)).cookie(admin))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.questions.length()").value(size))
                    .andReturn()).get("fingerprint").asText();
            mvc.perform(post("/api/admin/courses/" + COURSE + "/publish").cookie(admin))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("CONTENT_EXAM_TOO_SMALL"));
            assertThat(learnerStepIds()).doesNotContain(STEP);
        }

        // banque complète : publiée, le module apparaît
        mvc.perform(withJson(put("/api/admin/exams/courses/" + COURSE),
                Map.of("fingerprint", fingerprint, "questions", examQuestions())).cookie(admin))
                .andExpect(status().isOk());
        mvc.perform(post("/api/admin/courses/" + COURSE + "/publish").cookie(admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.published").value(true));
        assertThat(learnerStepIds()).contains(STEP);
        mvc.perform(get("/api/courses/" + COURSE).cookie(learner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Vector stores"));
        assertThat(questions.findByCourseIdOrderByPositionAsc(COURSE)).hasSizeGreaterThanOrEqualTo(10);
    }

    /**
     * Story #64 (critères d'acceptation) : seul un ADMIN administre ; un cours s'enregistre en brouillon puis se publie,
     * seulement avec au moins 15 questions d'examen ; une modification de l'examen d'un cours PUBLIÉ ne change ni le
     * score ni la correction réaffichée d'une tentative passée (copie figée des questions posées).
     */
    @Test
    void storySixtyFourEditingAPublishedCourseLeavesPastExamAttemptsUntouched() throws Exception {
        assertThat(ExamDefinition.MIN_BANK_SIZE).isEqualTo(15);
        mvc.perform(withJson(post("/api/admin/courses"), Map.of("id", COURSE, "stepId", "python",
                "title", "Vector databases", "markdown", MARKDOWN)).cookie(learner)).andExpect(status().isForbidden());
        mvc.perform(withJson(post("/api/admin/steps"), Map.of("id", STEP, "title", "Vector search",
                "description", "Search by meaning.", "prerequisites", List.of())).cookie(admin))
                .andExpect(status().isCreated());
        mvc.perform(withJson(post("/api/admin/courses"), Map.of("id", COURSE, "stepId", STEP,
                        "title", "Vector databases", "summary", "Draft.", "markdown", MARKDOWN)).cookie(admin))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.published").value(false));
        mvc.perform(get("/api/courses/" + COURSE).cookie(learner)).andExpect(status().isNotFound());

        // 14 questions : refusé ; 15 : publié
        String fingerprint = detailBank(COURSE).get("fingerprint").asText();
        List<Map<String, Object>> fourteen = new ArrayList<>(examQuestions().subList(0, 12));
        fourteen.addAll(examQuestions().subList(ExamDefinition.MIN_BANK_SIZE - 2, ExamDefinition.MIN_BANK_SIZE));
        fingerprint = body(mvc.perform(withJson(put("/api/admin/exams/courses/" + COURSE),
                        Map.of("fingerprint", fingerprint, "questions", fourteen)).cookie(admin))
                .andExpect(status().isOk()).andReturn()).get("fingerprint").asText();
        mvc.perform(post("/api/admin/courses/" + COURSE + "/publish").cookie(admin))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CONTENT_EXAM_TOO_SMALL"));
        fingerprint = body(mvc.perform(withJson(put("/api/admin/exams/courses/" + COURSE),
                        Map.of("fingerprint", fingerprint, "questions", examQuestions())).cookie(admin))
                .andExpect(status().isOk()).andReturn()).get("fingerprint").asText();
        mvc.perform(post("/api/admin/courses/" + COURSE + "/publish").cookie(learner))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/admin/courses/" + COURSE + "/publish").cookie(admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.published").value(true));

        // l'apprenant lit le cours puis réussit l'examen
        JsonNode course = body(mvc.perform(get("/api/courses/" + COURSE).cookie(learner))
                .andExpect(status().isOk()).andReturn());
        for (JsonNode section : course.get("sections")) {
            mvc.perform(withJson(put("/api/progress/" + COURSE), Map.of("section", section.get("order").asInt()))
                    .cookie(learner)).andExpect(status().isOk());
        }
        JsonNode exam = body(mvc.perform(get("/api/exams/" + COURSE).cookie(learner))
                .andExpect(status().isOk()).andReturn());
        Map<String, String> answers = new LinkedHashMap<>();
        Map<String, String> prompts = new LinkedHashMap<>();
        exam.get("questions").forEach(q -> {
            String id = q.get("id").asText();
            answers.put(id, id.equals("tf") ? "true" : id.equals("sa") ? "numbers" : "a");
            prompts.put(id, q.get("prompt").asText());
        });
        JsonNode graded = body(mvc.perform(withJson(post("/api/exams/" + COURSE + "/attempts"),
                        Map.of("answers", answers)).cookie(learner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.passed").value(true)).andReturn());

        // l'admin modifie TOUTES les questions du cours publié : énoncés, bonnes réponses, explications
        List<Map<String, Object>> edited = new ArrayList<>();
        for (Map<String, Object> q : examQuestions()) {
            Map<String, Object> copy = new LinkedHashMap<>(q);
            copy.put("prompt", q.get("id").equals("tf") ? "Approximate indexes are slower."
                    : q.get("prompt").toString().replace("?", " in the new version?"));
            copy.put("explanation", "The explanation was rewritten.");
            if (q.get("id").equals("tf")) {
                copy.put("correctOptionId", "false");
            } else if (q.get("id").equals("sa")) {
                copy.put("acceptedAnswers", List.of("vectors"));
            } else {
                copy.put("correctOptionId", "b");
            }
            edited.add(copy);
        }
        mvc.perform(withJson(put("/api/admin/exams/courses/" + COURSE),
                Map.of("fingerprint", fingerprint, "questions", edited)).cookie(admin)).andExpect(status().isOk());

        // la tentative passée est inchangée : score, réussite, correction et énoncés d'alors
        JsonNode latest = body(mvc.perform(get("/api/exams/" + COURSE + "/attempts/latest").cookie(learner))
                .andExpect(status().isOk()).andReturn());
        assertThat(latest.at("/result/corrections")).isEqualTo(graded.get("corrections"));
        assertThat(latest.at("/result/correct").asInt()).isEqualTo(graded.get("correct").asInt());
        assertThat(latest.at("/result/passed").asBoolean()).isTrue();
        latest.at("/exam/questions").forEach(q ->
                assertThat(q.get("prompt").asText()).isEqualTo(prompts.get(q.get("id").asText())));
        mvc.perform(get("/api/exams/" + COURSE + "/attempts").cookie(learner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.attempts").value(1))
                .andExpect(jsonPath("$.bestScorePercent").value(100));
        assertThat(learnerCourseStatus(COURSE)).isEqualTo("VALIDATED");
        mongo.remove(new Query(org.springframework.data.mongodb.core.query.Criteria.where("courseId").is(COURSE)),
                com.learnai.exam.ExamAttempt.class);
    }

    private String learnerCourseStatus(String courseId) throws Exception {
        JsonNode roadmap = body(mvc.perform(get("/api/roadmap").cookie(learner)).andExpect(status().isOk()).andReturn());
        for (JsonNode step : roadmap.get("steps")) {
            for (JsonNode c : step.get("courses")) {
                if (c.get("id").asText().equals(courseId)) {
                    return c.get("status").asText();
                }
            }
        }
        return null;
    }

    /**
     * Story #153 : un module (étape) a son propre état de publication : retiré, il disparaît pour les apprenants avec
     * ses cours (404), y compris après un redémarrage (seeders) ; republié, il revient ; un module sans cours publié
     * ne se publie pas (409) ; la structure d'administration expose {@code published} et {@code publication}.
     */
    @Test
    void storyOneFiftyThreeAModuleIsUnpublishedAndPublishedOnItsOwn() throws Exception {
        assertThat(learnerStepIds()).contains("python");
        mvc.perform(post("/api/admin/steps/python/unpublish").cookie(learner)).andExpect(status().isForbidden());
        mvc.perform(post("/api/admin/steps/unknown-step/unpublish").cookie(admin)).andExpect(status().isNotFound());

        mvc.perform(post("/api/admin/steps/python/unpublish").cookie(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.published").value(false))
                .andExpect(jsonPath("$.publication").value("UNPUBLISHED"))
                .andExpect(jsonPath("$.hiddenFromLearners").value(true));
        assertThat(learnerStepIds()).doesNotContain("python").isNotEmpty();
        assertThat(learnerCourseIds()).doesNotContain("python-basics");
        mvc.perform(get("/api/courses/python-basics").cookie(learner)).andExpect(status().isNotFound());
        assertThat(courses.findById("python-basics").orElseThrow().isPublished()).isTrue(); // cours inchangé

        // redémarrage : la base fait foi
        roadmapSeeder.load(roadmapSeeder.readDefault());
        assertThat(learnerStepIds()).doesNotContain("python");
        JsonNode structure = body(mvc.perform(get("/api/admin/courses").cookie(admin)).andExpect(status().isOk())
                .andReturn());
        JsonNode python = null;
        for (JsonNode step : structure.get("steps")) {
            if (step.get("id").asText().equals("python")) {
                python = step;
            } else {
                assertThat(step.get("published").asBoolean()).isTrue();
            }
        }
        assertThat(python).isNotNull();
        assertThat(python.get("publication").asText()).isEqualTo("UNPUBLISHED");
        assertThat(python.get("courses").size()).isPositive();

        // une modification du module garde sa publication
        mvc.perform(withJson(put("/api/admin/steps/python"), Map.of("title", "Python again",
                        "description", "Edited.")).cookie(admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.published").value(false));

        mvc.perform(post("/api/admin/steps/python/publish").cookie(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.published").value(true))
                .andExpect(jsonPath("$.publication").value("PUBLISHED"));
        assertThat(learnerStepIds()).contains("python");
        mvc.perform(get("/api/courses/python-basics").cookie(learner)).andExpect(status().isOk());

        // module créé en ligne sans cours publié : non publiable, état explicite
        mvc.perform(withJson(post("/api/admin/steps"), Map.of("id", STEP, "title", "Vector search",
                        "prerequisites", List.of())).cookie(admin))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.publication").value("NO_PUBLISHED_COURSE"));
        mvc.perform(post("/api/admin/steps/" + STEP + "/unpublish").cookie(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.publication").value("UNPUBLISHED"));
        mvc.perform(post("/api/admin/steps/" + STEP + "/publish").cookie(admin)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONTENT_STEP_NOT_PUBLISHABLE"));
    }

    private JsonNode detailBank(String courseId) throws Exception {
        return body(mvc.perform(get("/api/admin/exams/courses/" + courseId).cookie(admin))
                .andExpect(status().isOk()).andReturn());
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
        assertThat(preview.at("/lessonSummary/0").asText()).isEqualTo("A vector database stores embeddings.");
        // Story #41 : le résumé de leçon (3 à 5 points) est obligatoire.
        mvc.perform(withJson(post("/api/admin/courses/preview"), Map.of("markdown",
                        MARKDOWN.substring(MARKDOWN.indexOf("## What")))).cookie(admin))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.markdown").value(org.hamcrest.Matchers.containsString("Lesson summary")));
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
        // story #57 : banque valide mais de moins de 15 questions => servie, mais le cours n'est pas publiable
        List<Map<String, Object>> small = new ArrayList<>(examQuestions().subList(0, 3));
        small.addAll(examQuestions().subList(ExamDefinition.MIN_BANK_SIZE - 2, ExamDefinition.MIN_BANK_SIZE));
        JsonNode smallBank = body(mvc.perform(withJson(put("/api/admin/exams/courses/" + COURSE),
                        Map.of("fingerprint", fingerprint, "questions", small)).cookie(admin))
                .andExpect(status().isOk()).andReturn());
        assertThat(smallBank.get("valid").asBoolean()).isTrue();
        assertThat(smallBank.get("minBankSize").asInt()).isEqualTo(ExamDefinition.MIN_BANK_SIZE);
        String tooSmall = "A course cannot be published until its exam bank has at least "
                + ExamDefinition.MIN_BANK_SIZE + " questions.";
        JsonNode smallDetail = detail(COURSE);
        assertThat(smallDetail.get("publicationBlockers").toString()).contains(tooSmall);
        // story #127 : motifs par code + paramètres (traduits par le front), taille venant de la constante
        JsonNode blocker = null;
        for (JsonNode b : smallDetail.get("blockers")) {
            if ("CONTENT_EXAM_TOO_SMALL".equals(b.get("code").asText())) {
                blocker = b;
            }
        }
        assertThat(blocker).isNotNull();
        assertThat(blocker.get("params").get("min").asInt()).isEqualTo(ExamDefinition.MIN_BANK_SIZE);
        assertThat(blocker.get("message").asText()).isEqualTo(tooSmall);
        mvc.perform(post("/api/admin/courses/" + COURSE + "/publish").cookie(admin))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONTENT_EXAM_TOO_SMALL"))
                .andExpect(jsonPath("$.message").value(tooSmall))
                .andExpect(jsonPath("$.params.min").value(ExamDefinition.MIN_BANK_SIZE))
                .andExpect(jsonPath("$.errors.exam").value(tooSmall))
                .andExpect(jsonPath("$.fieldParams.exam.min").value(ExamDefinition.MIN_BANK_SIZE));
        fingerprint = smallBank.get("fingerprint").asText();
        bank = body(mvc.perform(withJson(put("/api/admin/exams/courses/" + COURSE),
                        Map.of("fingerprint", fingerprint, "questions", examQuestions())).cookie(admin))
                .andExpect(status().isOk()).andReturn());
        assertThat(bank.get("valid").asBoolean()).isTrue();
        assertThat(bank.get("questions")).hasSize(ExamDefinition.MIN_BANK_SIZE);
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
        String markdown = detail.get("markdown").asText().replaceFirst("(?m)^## ([^\\n]+)", "## $1 (edited)");
        mvc.perform(withJson(put("/api/admin/courses/python-basics"), Map.of("stepId", detail.get("stepId").asText(),
                        "title", "Python basics (edited)", "summary", detail.get("summary").asText(),
                        "markdown", markdown)).cookie(admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.editedOnline").value(true));
        // Story #59 : les flashcards des points clés suivent aussitôt le contenu enregistré.
        assertThat(flashcards.findById(com.learnai.flashcard.Flashcard.takeawayIdOf("python-basics", 1, 1))
                .orElseThrow().front()).contains("(edited) — ");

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

    // ------------------------------------------------------------------ story #114

    private JsonNode detail(String courseId) throws Exception {
        return body(mvc.perform(get("/api/admin/courses/" + courseId).cookie(admin)).andExpect(status().isOk())
                .andReturn());
    }

    private JsonNode structureCourse(String courseId) throws Exception {
        JsonNode structure = body(mvc.perform(get("/api/admin/courses").cookie(admin)).andReturn());
        for (JsonNode step : structure.get("steps")) {
            for (JsonNode course : step.get("courses")) {
                if (course.get("id").asText().equals(courseId)) {
                    return course;
                }
            }
        }
        throw new AssertionError(courseId);
    }

    /** Simule une version plus ancienne du fichier comme base de la modification en ligne (= fichier modifié depuis). */
    private void fileChangedSinceTheOnlineEdit(Class<?> type, String id) {
        mongo.updateFirst(Query.query(Criteria.where("_id").is(id)), new Update().set("fileSha256", "older-file"), type);
    }

    @Test
    void aNewerDeliveredFileOfAnElementEditedOnlineIsReportedThenTakenBackOnRequest() throws Exception {
        JsonNode before = detail("python-basics");
        assertThat(before.get("fileUpdatePending").asBoolean()).isFalse();
        assertThat(before.get("revertible").asBoolean()).isFalse();
        String fileTitle = before.get("title").asText();
        mvc.perform(withJson(put("/api/admin/courses/python-basics"), Map.of("stepId", "python",
                        "title", "Python basics (edited)", "summary", before.get("summary").asText(),
                        "markdown", before.get("markdown").asText().replaceFirst("(?m)^## ([^\\n]+)", "## $1 (edited)")))
                        .cookie(admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.revertible").value(true))
                .andExpect(jsonPath("$.fileUpdatePending").value(false));
        mvc.perform(withJson(put("/api/admin/steps/python"), Map.of("title", "Python (edited)",
                "description", "Edited.")).cookie(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.revertible").value(true));

        // redémarrage, fichiers INCHANGÉS : rien à signaler
        roadmapSeeder.load(roadmapSeeder.readDefault());
        contentSeeder.load(contentSeeder.readDefault());
        assertThat(detail("python-basics").get("fileUpdatePending").asBoolean()).isFalse();

        // les fichiers livrés ont changé depuis : signalé (cours, contenu, étape), la version en ligne reste en place
        fileChangedSinceTheOnlineEdit(Course.class, "python-basics");
        fileChangedSinceTheOnlineEdit(Step.class, "python");
        roadmapSeeder.load(roadmapSeeder.readDefault());
        assertThat(detail("python-basics").get("fileUpdatePending").asBoolean()).isTrue();
        assertThat(courses.findById("python-basics").orElseThrow().getTitle()).isEqualTo("Python basics (edited)");
        assertThat(structureCourse("python-basics").get("fileUpdatePending").asBoolean()).isTrue();
        JsonNode structure = body(mvc.perform(get("/api/admin/courses").cookie(admin)).andReturn());
        assertThat(structure.at("/steps/0/fileUpdatePending").asBoolean()).isTrue();
        fileChangedSinceTheOnlineEdit(CourseContent.class, "python-basics");
        contentSeeder.load(contentSeeder.readDefault());
        assertThat(contents.findById("python-basics").orElseThrow().getPendingFileSha256()).isNotNull();
        assertThat(contents.findById("python-basics").orElseThrow().getSections().get(0).title()).endsWith("(edited)");

        // rendre la main aux fichiers livrés depuis l'écran : cours, contenu, étape
        mvc.perform(post("/api/admin/courses/python-basics/unpublish").cookie(admin)).andExpect(status().isOk());
        JsonNode reverted = body(mvc.perform(post("/api/admin/courses/python-basics/revert").cookie(admin))
                .andExpect(status().isOk()).andReturn());
        assertThat(reverted.get("title").asText()).isEqualTo(fileTitle);
        assertThat(reverted.get("editedOnline").asBoolean()).isFalse();
        assertThat(reverted.get("published").asBoolean()).isTrue();
        assertThat(reverted.get("fileUpdatePending").asBoolean()).isFalse();
        assertThat(reverted.get("revertible").asBoolean()).isFalse();
        assertThat(reverted.at("/review/source").asText()).isEqualTo("FILES");
        CourseContent content = contents.findById("python-basics").orElseThrow();
        assertThat(content.isEditedOnline()).isFalse();
        assertThat(content.getSections().get(0).title()).doesNotEndWith("(edited)");
        assertThat(learnerCourseIds()).contains("python-basics");
        mvc.perform(post("/api/admin/steps/python/revert").cookie(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.editedOnline").value(false)).andExpect(jsonPath("$.fileUpdatePending").value(false));
        assertThat(steps.findById("python").orElseThrow().getTitle()).isNotEqualTo("Python (edited)");

        // ce qui a été créé en ligne n'a pas de fichier à reprendre
        mvc.perform(withJson(post("/api/admin/steps"), Map.of("id", STEP, "title", "Vector search",
                "prerequisites", List.of())).cookie(admin)).andExpect(status().isCreated());
        mvc.perform(post("/api/admin/steps/" + STEP + "/revert").cookie(admin)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(
                        "This was created online: there is no delivered file to go back to."));
        mvc.perform(post("/api/admin/courses/nope/revert").cookie(admin)).andExpect(status().isNotFound());
        mvc.perform(post("/api/admin/courses/python-basics/revert").cookie(learner)).andExpect(status().isForbidden());
    }

    @Test
    void aCourseCreatedOnlineIsRankedAfterTheCoursesTheFilesAddLaterToItsStep() throws Exception {
        mvc.perform(withJson(post("/api/admin/courses"), Map.of("id", COURSE, "stepId", "python",
                        "title", "Vector databases", "markdown", MARKDOWN)).cookie(admin))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.order").value(5));

        // une nouvelle version du fichier ajoute un cours à la même étape (même rang 5 qu'avant la story)
        RoadmapDefinition file = roadmapSeeder.readDefault();
        List<RoadmapDefinition.StepDefinition> stepsOfFile = new ArrayList<>(file.steps());
        RoadmapDefinition.StepDefinition python = stepsOfFile.get(0);
        List<RoadmapDefinition.CourseDefinition> pythonCourses = new ArrayList<>(python.courses());
        pythonCourses.add(new RoadmapDefinition.CourseDefinition("python-new-file-course", "New", "Added by a file."));
        stepsOfFile.set(0, new RoadmapDefinition.StepDefinition(python.id(), python.title(), python.description(),
                python.prerequisites(), pythonCourses));
        try {
            roadmapSeeder.load(new RoadmapDefinition(file.id(), file.title(), file.description(), stepsOfFile));
            List<Course> ranked = courses.findByRoadmapIdOrderByOrderAsc(file.id()).stream()
                    .filter(c -> c.getStepId().equals("python")).toList();
            assertThat(ranked).extracting(Course::getOrder).containsExactlyInAnyOrder(1, 2, 3, 4, 5, 6);
            assertThat(courses.findById("python-new-file-course").orElseThrow().getOrder()).isEqualTo(5);
            assertThat(courses.findById(COURSE).orElseThrow().getOrder()).isEqualTo(6);
            assertThat(courses.findById(COURSE).orElseThrow().isEditedOnline()).isTrue();
        } finally {
            roadmapSeeder.load(roadmapSeeder.readDefault());
        }
        assertThat(courses.findById(COURSE).orElseThrow().getOrder()).isEqualTo(5);
    }

    @Test
    void aDeliveredQuestionRemovedOnlineStaysRemovedAfterARestartUntilTheCourseIsReverted() throws Exception {
        JsonNode bank = body(mvc.perform(get("/api/admin/exams/courses/python-basics").cookie(admin)).andReturn());
        List<Map<String, Object>> kept = new ArrayList<>();
        bank.get("questions").forEach(q -> kept.add(json.convertValue(q, Map.class)));
        String removed = (String) kept.remove(0).get("id");
        mvc.perform(withJson(put("/api/admin/exams/courses/python-basics"),
                        Map.of("fingerprint", bank.get("fingerprint").asText(), "questions", kept)).cookie(admin))
                .andExpect(status().isOk());
        assertThat(removals.findByCourseId("python-basics")).extracting(ExamQuestionRemoval::questionId)
                .containsExactly(removed);

        // redémarrage, fichier d'examen inchangé : la question ne revient pas
        examSeeder.load();
        assertThat(questions.findByCourseIdOrderByPositionAsc("python-basics")).extracting(ExamQuestion::questionId)
                .doesNotContain(removed).hasSize(kept.size());

        // rendre le cours à ses fichiers remet la question livrée
        mvc.perform(post("/api/admin/courses/python-basics/revert").cookie(admin)).andExpect(status().isOk());
        assertThat(questions.findByCourseIdOrderByPositionAsc("python-basics")).extracting(ExamQuestion::questionId)
                .contains(removed).hasSize(kept.size() + 1);
        assertThat(removals.findByCourseId("python-basics")).isEmpty();
    }

    /** Crée un cours en ligne avec son examen ; renvoie son détail. */
    private JsonNode createdCourseWithExam() throws Exception {
        mvc.perform(withJson(post("/api/admin/steps"), Map.of("id", STEP, "title", "Vector search",
                "prerequisites", List.of())).cookie(admin)).andExpect(status().isCreated());
        mvc.perform(withJson(post("/api/admin/courses"), Map.of("id", COURSE, "stepId", STEP,
                "title", "Vector databases", "markdown", MARKDOWN)).cookie(admin)).andExpect(status().isCreated());
        String fingerprint = body(mvc.perform(get("/api/admin/exams/courses/" + COURSE).cookie(admin)).andReturn())
                .get("fingerprint").asText();
        mvc.perform(withJson(put("/api/admin/exams/courses/" + COURSE),
                Map.of("fingerprint", fingerprint, "questions", examQuestions())).cookie(admin))
                .andExpect(status().isOk());
        return detail(COURSE);
    }

    @Test
    void aCourseManagedOnlineIsReviewedOnlineAndExportedForTheLanguageCheck() throws Exception {
        JsonNode detail = createdCourseWithExam();
        assertThat(detail.at("/review/source").asText()).isEqualTo("ONLINE");
        assertThat(detail.at("/review/kind").asText()).isEqualTo("NOT_REVIEWED");
        assertThat(detail.get("reviewRequired").asBoolean()).isFalse();
        mvc.perform(post("/api/admin/courses/" + COURSE + "/publish").cookie(admin)).andExpect(status().isOk());
        mvc.perform(get("/api/courses/" + COURSE).cookie(learner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.review.kind").value("NOT_REVIEWED"));

        // export pour LanguageTool (scripts/online-content-check.py)
        mvc.perform(get("/api/admin/courses/" + COURSE + "/export").cookie(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.courseId").value(COURSE))
                .andExpect(jsonPath("$.markdown").value(MARKDOWN))
                .andExpect(jsonPath("$.exam.courseId").value(COURSE))
                .andExpect(jsonPath("$.exam.questions.length()").value(ExamDefinition.MIN_BANK_SIZE));

        // relecture : tous les points, version affichée
        String sha = detail.get("contentSha256").asText();
        mvc.perform(withJson(post("/api/admin/courses/" + COURSE + "/review"),
                        Map.of("contentSha256", sha, "checked", List.of("english"))).cookie(admin))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.checked").exists());
        mvc.perform(withJson(post("/api/admin/courses/" + COURSE + "/review"),
                        Map.of("contentSha256", "stale", "checked", OnlineCourseReviews.CHECKLIST)).cookie(admin))
                .andExpect(status().isConflict());
        mvc.perform(withJson(post("/api/admin/courses/" + COURSE + "/review"),
                        Map.of("contentSha256", sha, "checked", OnlineCourseReviews.CHECKLIST)).cookie(learner))
                .andExpect(status().isForbidden());
        mvc.perform(withJson(post("/api/admin/courses/" + COURSE + "/review"),
                        Map.of("contentSha256", sha, "checked", OnlineCourseReviews.CHECKLIST)).cookie(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.review.kind").value("HUMAN"))
                .andExpect(jsonPath("$.review.reviewer").value("admin@example.com"));
        mvc.perform(get("/api/courses/" + COURSE).cookie(learner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.review.kind").value("HUMAN"));

        // un cours des fichiers se relit avec le registre livré
        mvc.perform(withJson(post("/api/admin/courses/python-basics/review"),
                        Map.of("contentSha256", sha, "checked", OnlineCourseReviews.CHECKLIST)).cookie(admin))
                .andExpect(status().isConflict());

        // l'examen change : la relecture ne vaut plus
        JsonNode bank = body(mvc.perform(get("/api/admin/exams/courses/" + COURSE).cookie(admin)).andReturn());
        List<Map<String, Object>> changed = examQuestions();
        changed.set(0, Map.of("id", "q1", "prompt", "Question number one, reworded?",
                "options", List.of(Map.of("id", "a", "label", "Answer A1"), Map.of("id", "b", "label", "B1")),
                "correctOptionId", "a", "explanation", "Because of reason 1.", "section", 1));
        mvc.perform(withJson(put("/api/admin/exams/courses/" + COURSE),
                Map.of("fingerprint", bank.get("fingerprint").asText(), "questions", changed)).cookie(admin))
                .andExpect(status().isOk());
        assertThat(detail(COURSE).at("/review/kind").asText()).isEqualTo("NOT_REVIEWED");
        mvc.perform(get("/api/courses/" + COURSE).cookie(learner))
                .andExpect(jsonPath("$.review.kind").value("NOT_REVIEWED"));
        // le contenu change : idem
        mvc.perform(withJson(post("/api/admin/courses/" + COURSE + "/review"),
                Map.of("contentSha256", sha, "checked", OnlineCourseReviews.CHECKLIST)).cookie(admin))
                .andExpect(status().isOk());
        mvc.perform(withJson(put("/api/admin/courses/" + COURSE), Map.of("stepId", STEP, "title", "Vector databases",
                "markdown", MARKDOWN.replace("Choosing an index", "Picking an index"))).cookie(admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.review.kind").value("NOT_REVIEWED"));
    }

    @Test
    void withARequiredHumanReviewACourseManagedOnlineIsPublishedAndChangedOnlyOnceReviewed() throws Exception {
        JsonNode detail = createdCourseWithExam();
        ReflectionTestUtils.setField(onlineReviews, "required", true);
        assertThat(detail(COURSE).get("publicationBlockers").toString())
                .contains("A human review of the current version is required");
        mvc.perform(post("/api/admin/courses/" + COURSE + "/publish").cookie(admin))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.errors.review").exists());
        mvc.perform(withJson(post("/api/admin/courses/" + COURSE + "/review"),
                Map.of("contentSha256", detail.get("contentSha256").asText(),
                        "checked", OnlineCourseReviews.CHECKLIST)).cookie(admin)).andExpect(status().isOk());
        mvc.perform(post("/api/admin/courses/" + COURSE + "/publish").cookie(admin)).andExpect(status().isOk());

        // publié : ni contenu ni examen ne changent sans nouvelle relecture
        mvc.perform(withJson(put("/api/admin/courses/" + COURSE), Map.of("stepId", STEP, "title", "Vector databases",
                        "markdown", MARKDOWN.replace("Choosing an index", "Picking an index"))).cookie(admin))
                .andExpect(status().isConflict());
        String fingerprint = body(mvc.perform(get("/api/admin/exams/courses/" + COURSE).cookie(admin)).andReturn())
                .get("fingerprint").asText();
        mvc.perform(withJson(put("/api/admin/exams/courses/" + COURSE),
                Map.of("fingerprint", fingerprint, "questions", examQuestions().subList(0, 4))).cookie(admin))
                .andExpect(status().isConflict());
        // le titre seul peut changer
        mvc.perform(withJson(put("/api/admin/courses/" + COURSE), Map.of("stepId", STEP, "title", "Vector stores"))
                .cookie(admin)).andExpect(status().isOk());
        assertThat(learnerCourseIds()).contains(COURSE);
        assertThat(guard.publishedWithoutReview()).isEmpty();
        guard.run(null);

        // examen modifié par un autre chemin (import, éditeur de questions) : relecture oubliée, cours dépublié
        guard.onExamBankChanged(new ExamBankChanged(Set.of(COURSE)));
        assertThat(courses.findById(COURSE).orElseThrow().isPublished()).isFalse();
        assertThat(learnerCourseIds()).doesNotContain(COURSE);

        // publié sans relecture (mode désactivé) : le démarrage avec relecture exigée est refusé
        ReflectionTestUtils.setField(onlineReviews, "required", false);
        mvc.perform(post("/api/admin/courses/" + COURSE + "/publish").cookie(admin)).andExpect(status().isOk());
        assertThat(guard.publishedWithoutReview()).containsExactly(COURSE);
        guard.run(null); // avertissement seulement
        ReflectionTestUtils.setField(onlineReviews, "required", true);
        assertThatThrownBy(() -> guard.run(null)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(COURSE);
    }

    // ------------------------------------------------------------------ story #115

    private static final String FRENCH = "Un index est très utile pour les grandes collections, avec une perte de "
            + "précision.";

    @Test
    void textsManagedOnlinePassTheEnglishCheckOfTheDeliveredFiles() throws Exception {
        createdCourseWithExam();
        String french = MARKDOWN.replace("An index trades a little accuracy for a lot of speed on large collections.",
                FRENCH);
        // l'aperçu signale la prose non anglaise (exceptions du cours)
        mvc.perform(withJson(post("/api/admin/courses/preview"), Map.of("markdown", french, "courseId", COURSE))
                        .cookie(admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.languageIssues[0]").value(
                        org.hamcrest.Matchers.startsWith("course: ")));
        // non publié : enregistré, problèmes listés, publication bloquée
        mvc.perform(withJson(put("/api/admin/courses/" + COURSE), Map.of("stepId", STEP, "title", "Vector databases",
                        "markdown", french)).cookie(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.languageIssues.length()").value(org.hamcrest.Matchers.greaterThan(0)))
                .andExpect(jsonPath("$.publicationBlockers").value(org.hamcrest.Matchers.hasItem(
                        "A course cannot be published until its texts pass the English check.")));
        mvc.perform(post("/api/admin/courses/" + COURSE + "/publish").cookie(admin))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.errors.language").exists());
        // une carte non anglaise d'un cours non publié est acceptée, puis bloque aussi la publication
        mvc.perform(withJson(put("/api/admin/courses/" + COURSE), Map.of("stepId", STEP, "title", "Vector databases",
                "markdown", MARKDOWN)).cookie(admin)).andExpect(status().isOk());
        mvc.perform(withJson(post("/api/admin/flashcards"), Map.of("courseId", COURSE, "id", "fr",
                "front", "Qu'est-ce qu'un vecteur ?", "back", "Une liste de nombres.")).cookie(admin))
                .andExpect(status().isCreated());
        assertThat(detail(COURSE).get("languageIssues").toString()).contains("flashcard fr");
        mvc.perform(post("/api/admin/courses/" + COURSE + "/publish").cookie(admin)).andExpect(status().isConflict());
        mvc.perform(delete("/api/admin/flashcards/" + COURSE + "/fr").cookie(admin)).andExpect(status().isNoContent());
        assertThat(detail(COURSE).get("languageIssues")).isEmpty();
        mvc.perform(post("/api/admin/courses/" + COURSE + "/publish").cookie(admin)).andExpect(status().isOk());

        // publié : contenu, examen (entier ou question par question) et cartes non anglais sont refusés
        mvc.perform(withJson(put("/api/admin/courses/" + COURSE), Map.of("stepId", STEP, "title", "Vector databases",
                        "markdown", french)).cookie(admin))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.markdown").value(
                        org.hamcrest.Matchers.startsWith("A published course only accepts correct English")));
        assertThat(contents.findById(COURSE).orElseThrow().source()).isEqualTo(MARKDOWN);
        JsonNode bank = body(mvc.perform(get("/api/admin/exams/courses/" + COURSE).cookie(admin)).andReturn());
        List<Map<String, Object>> changed = examQuestions();
        changed.set(0, Map.of("id", "q1", "prompt", "Pourquoi les index sont-ils très utiles pour les collections ?",
                "options", List.of(Map.of("id", "a", "label", "Answer A1"), Map.of("id", "b", "label", "B1")),
                "correctOptionId", "a", "explanation", "Because of reason 1.", "section", 1));
        mvc.perform(withJson(put("/api/admin/exams/courses/" + COURSE),
                        Map.of("fingerprint", bank.get("fingerprint").asText(), "questions", changed)).cookie(admin))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.questions").value(
                        org.hamcrest.Matchers.containsString("exam: ")));
        JsonNode q1 = body(mvc.perform(get("/api/admin/exams/questions/" + COURSE + "/q1").cookie(admin)).andReturn());
        mvc.perform(withJson(put("/api/admin/exams/questions/" + COURSE + "/q1"),
                        Map.of("fingerprint", q1.get("fingerprint").asText(), "question", changed.get(0))).cookie(admin))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.question").exists());
        mvc.perform(withJson(post("/api/admin/flashcards"), Map.of("courseId", COURSE,
                        "front", "Qu'est-ce qu'un vecteur ?", "back", "Une liste de nombres.")).cookie(admin))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.front").exists());
        // en anglais correct, tout passe
        mvc.perform(withJson(put("/api/admin/courses/" + COURSE), Map.of("stepId", STEP, "title", "Vector databases",
                        "markdown", MARKDOWN.replace("Choosing an index", "Picking an index"))).cookie(admin))
                .andExpect(status().isOk());
        // les cours livrés passent le contrôle (mêmes règles et exceptions que leurs tests)
        assertThat(detail("python-basics").get("languageIssues")).isEmpty();
        assertThat(detail("llm-embeddings-rag").get("languageIssues")).isEmpty();
    }

    @Test
    void withARequiredHumanReviewTheQuestionEditorRefusesInsteadOfUnpublishing() throws Exception {
        JsonNode detail = createdCourseWithExam();
        ReflectionTestUtils.setField(onlineReviews, "required", true);
        mvc.perform(withJson(post("/api/admin/courses/" + COURSE + "/review"),
                Map.of("contentSha256", detail.get("contentSha256").asText(),
                        "checked", OnlineCourseReviews.CHECKLIST)).cookie(admin)).andExpect(status().isOk());
        mvc.perform(post("/api/admin/courses/" + COURSE + "/publish").cookie(admin)).andExpect(status().isOk());

        JsonNode q1 = body(mvc.perform(get("/api/admin/exams/questions/" + COURSE + "/q1").cookie(admin)).andReturn());
        Map<String, Object> reworded = new java.util.HashMap<>(examQuestions().get(0));
        reworded.put("prompt", "Question number one, reworded?");
        mvc.perform(withJson(put("/api/admin/exams/questions/" + COURSE + "/q1"),
                        Map.of("fingerprint", q1.get("fingerprint").asText(), "question", reworded)).cookie(admin))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(com.learnai.roadmap.ContentAdminException.PUBLISHED_NEEDS_REVIEW));
        // rien n'a changé : question, publication, relecture
        assertThat(questions.findById(ExamQuestion.idOf(COURSE, "q1")).orElseThrow().prompt())
                .isEqualTo("Question number 1?");
        assertThat(courses.findById(COURSE).orElseThrow().isPublished()).isTrue();
        assertThat(detail(COURSE).at("/review/kind").asText()).isEqualTo("HUMAN");
        assertThat(learnerCourseIds()).contains(COURSE);

        // dépublié, la question change (puis la relecture est à refaire)
        mvc.perform(post("/api/admin/courses/" + COURSE + "/unpublish").cookie(admin)).andExpect(status().isOk());
        mvc.perform(withJson(put("/api/admin/exams/questions/" + COURSE + "/q1"),
                        Map.of("fingerprint", q1.get("fingerprint").asText(), "question", reworded)).cookie(admin))
                .andExpect(status().isOk());
        assertThat(detail(COURSE).at("/review/kind").asText()).isEqualTo("NOT_REVIEWED");
        // sans relecture exigée, l'éditeur de questions reste libre sur un cours publié
        ReflectionTestUtils.setField(onlineReviews, "required", false);
        mvc.perform(post("/api/admin/courses/" + COURSE + "/publish").cookie(admin)).andExpect(status().isOk());
        JsonNode current = body(mvc.perform(get("/api/admin/exams/questions/" + COURSE + "/q1").cookie(admin))
                .andReturn());
        reworded.put("prompt", "Question number one, reworded again?");
        mvc.perform(withJson(put("/api/admin/exams/questions/" + COURSE + "/q1"),
                        Map.of("fingerprint", current.get("fingerprint").asText(), "question", reworded)).cookie(admin))
                .andExpect(status().isOk());
    }

    @Test
    void goingBackToTheDeliveredFileRestoresTheWholeExamAndRemovesTheCardsAddedOnline() throws Exception {
        String course = "python-basics";
        List<ExamQuestion> delivered = ExamQuestion.bankOf(examCatalog.find(course).orElseThrow());
        // question livrée modifiée en base (éditeur de questions)
        String edited = delivered.get(1).questionId();
        JsonNode question = body(mvc.perform(get("/api/admin/exams/questions/" + course + "/" + edited).cookie(admin))
                .andReturn());
        Map<String, Object> changed = json.convertValue(question.get("question"), Map.class);
        changed.put("explanation", "An explanation rewritten online, which the delivered file does not have.");
        mvc.perform(withJson(put("/api/admin/exams/questions/" + course + "/" + edited),
                        Map.of("fingerprint", question.get("fingerprint").asText(), "question", changed)).cookie(admin))
                .andExpect(status().isOk());
        // examen entier : une question livrée retirée, une question saisie en ligne ajoutée
        JsonNode bank = body(mvc.perform(get("/api/admin/exams/courses/" + course).cookie(admin)).andReturn());
        List<Map<String, Object>> wanted = new ArrayList<>();
        bank.get("questions").forEach(q -> wanted.add(json.convertValue(q, Map.class)));
        String removed = (String) wanted.remove(0).get("id");
        wanted.add(Map.of("id", "online-only", "prompt", "Which keyword defines a function in Python?",
                "options", List.of(Map.of("id", "a", "label", "def"), Map.of("id", "b", "label", "func")),
                "correctOptionId", "a", "explanation", "A function starts with the def keyword.", "section", 1));
        mvc.perform(withJson(put("/api/admin/exams/courses/" + course),
                        Map.of("fingerprint", bank.get("fingerprint").asText(), "questions", wanted)).cookie(admin))
                .andExpect(status().isOk());
        // carte saisie en ligne
        mvc.perform(withJson(post("/api/admin/flashcards"), Map.of("courseId", course, "id", "slicing",
                "front", "What does `s[::-1]` return?", "back", "The reversed sequence.")).cookie(admin))
                .andExpect(status().isCreated());
        // le contenu est géré en ligne
        JsonNode before = detail(course);
        mvc.perform(withJson(put("/api/admin/courses/" + course), Map.of("stepId", "python",
                "title", before.get("title").asText(), "summary", before.get("summary").asText(),
                "markdown", before.get("markdown").asText().replaceFirst("(?m)^## ([^\\n]+)", "## $1 (edited)")))
                .cookie(admin)).andExpect(status().isOk());

        mvc.perform(post("/api/admin/courses/" + course + "/revert").cookie(admin)).andExpect(status().isOk());

        // l'examen est EXACTEMENT le fichier livré (questions, versions, rangs, empreintes)
        assertThat(questions.findByCourseIdOrderByPositionAsc(course)).containsExactlyElementsOf(delivered);
        assertThat(removals.findByCourseId(course)).isEmpty();
        // rien n'est perdu : la version modifiée en base et la question saisie en ligne sont au journal
        assertThat(revisions.findByQuestionKeyOrderByRecordedAtAsc(ExamQuestion.idOf(course, edited)))
                .anyMatch(r -> r.content().explanation().startsWith("An explanation rewritten online"));
        assertThat(revisions.findByQuestionKeyOrderByRecordedAtAsc(ExamQuestion.idOf(course, "online-only")))
                .isNotEmpty();
        // les cartes saisies en ligne sont retirées (carte servie retirée, états gardés pendant la rétention)
        assertThat(mongo.exists(Query.query(Criteria.where("courseId").is(course)), OnlineFlashcard.class)).isFalse();
        assertThat(flashcards.findById(Flashcard.onlineIdOf(course, "slicing")).orElseThrow().active()).isFalse();
        assertThat(flashcards.findById(course + ":" + removed).orElseThrow().active()).isTrue();
        assertThat(flashcards.findById(course + ":online-only").filter(Flashcard::active)).isEmpty();
        // un nouveau démarrage ne change plus rien
        assertThat(examSeeder.load()).isZero();
    }

    @Test
    void elementsEditedOnlineBeforeFileVersionsWereRecordedTakeTheCurrentFileAsTheirBase() throws Exception {
        JsonNode before = detail("python-basics");
        mvc.perform(withJson(put("/api/admin/courses/python-basics"), Map.of("stepId", "python",
                "title", "Python basics (edited)", "summary", before.get("summary").asText(),
                "markdown", before.get("markdown").asText().replaceFirst("(?m)^## ([^\\n]+)", "## $1 (edited)")))
                .cookie(admin)).andExpect(status().isOk());
        mvc.perform(withJson(put("/api/admin/steps/python"), Map.of("title", "Python (edited)",
                "description", "Edited.")).cookie(admin)).andExpect(status().isOk());
        // documents tels qu'écrits avant la story #114 (aucune version de fichier) puis par son 1er démarrage
        // (version du fichier notée « en attente » faute de base)
        for (Class<?> type : List.of(Course.class, Step.class, CourseContent.class)) {
            String id = type == Step.class ? "python" : "python-basics";
            mongo.updateFirst(Query.query(Criteria.where("_id").is(id)),
                    new Update().unset("fileSha256").set("pendingFileSha256", "file-at-first-restart"), type);
        }

        roadmapSeeder.load(roadmapSeeder.readDefault());
        contentSeeder.load(contentSeeder.readDefault());

        assertThat(detail("python-basics").get("fileUpdatePending").asBoolean()).isFalse();
        assertThat(structureCourse("python-basics").get("fileUpdatePending").asBoolean()).isFalse();
        JsonNode structure = body(mvc.perform(get("/api/admin/courses").cookie(admin)).andReturn());
        assertThat(structure.at("/steps/0/fileUpdatePending").asBoolean()).isFalse();
        assertThat(courses.findById("python-basics").orElseThrow().getFileSha256()).isNotNull();
        assertThat(steps.findById("python").orElseThrow().getFileSha256()).isNotNull();
        CourseContent content = contents.findById("python-basics").orElseThrow();
        assertThat(content.getFileSha256())
                .isEqualTo(com.learnai.roadmap.FileVersions.markdown(contentSeeder.readDefault().get("python-basics")));
        assertThat(content.getPendingFileSha256()).isNull();
        // la modification en ligne reste en place
        assertThat(courses.findById("python-basics").orElseThrow().getTitle()).isEqualTo("Python basics (edited)");
        assertThat(content.getSections().get(0).title()).endsWith("(edited)");

        // une version suivante du fichier est de nouveau signalée
        fileChangedSinceTheOnlineEdit(Course.class, "python-basics");
        roadmapSeeder.load(roadmapSeeder.readDefault());
        assertThat(detail("python-basics").get("fileUpdatePending").asBoolean()).isTrue();
    }
}
