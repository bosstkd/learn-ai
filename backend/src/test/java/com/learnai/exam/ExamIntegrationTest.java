package com.learnai.exam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.course.CourseContentRepository;
import com.learnai.course.CourseReading;
import com.learnai.course.CourseReadingRepository;
import com.learnai.course.CourseSection;
import com.learnai.course.EnglishText;
import com.learnai.progress.CourseProgress;
import com.learnai.progress.CourseProgressRepository;
import com.learnai.roadmap.ProgressStatus;
import com.learnai.roadmap.CourseRepository;
import com.learnai.support.Accounts;
import com.learnai.support.RecordingMailer;
import com.learnai.support.Sessions;
import com.learnai.support.SharedContextIntegrationTest;
import com.learnai.user.UserRepository;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Examen de fin de cours : {@code GET /api/exams/{courseId}}, {@code POST /api/exams/{courseId}/attempts}, protégés
 * comme le cours et, story #22, servis seulement une fois toutes les sections lues.
 */
class ExamIntegrationTest extends SharedContextIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ExamService examService;

    @Autowired
    private RecordingMailer mailer;

    @Autowired
    private ObjectMapper json;

    @Autowired
    private UserRepository users;

    @Autowired
    private CourseProgressRepository progress;

    @Autowired
    private CourseRepository courses;

    @Autowired
    private ExamCatalog catalog;

    @Autowired
    private ExamAttemptRepository attempts;

    @Autowired
    private ExamDrawRepository draws;

    @Autowired
    private ExamBank examBank;

    @Autowired
    private ExamQuestionRevisionRepository revisionJournal;

    @Autowired
    private ExamReviewScheduleMigration scheduleMigration;

    @Autowired
    private ExamReviewScheduleRepository schedules;

    @Autowired
    private CourseContentRepository contents;

    @Autowired
    private CourseReadingRepository readings;

    private String userId;
    private String token;

    @BeforeEach
    void setUp() throws Exception {
        users.deleteAll();
        progress.deleteAll();
        attempts.deleteAll();
        draws.deleteAll();
        readings.deleteAll();
        MvcResult registered = Accounts.register(mvc, mailer, "ada@example.com", "secret123456");
        userId = json.readTree(registered.getResponse().getContentAsString()).at("/user/id").asText();
        token = Sessions.token(registered);
    }

    private ResultActions submit(String courseId, Map<String, String> answers) throws Exception {
        return mvc.perform(post("/api/exams/" + courseId + "/attempts").cookie(Sessions.cookie(token))
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("answers", answers))));
    }

    /** Toutes les sections du cours sont lues (story #22 : condition d'accès à l'examen). */
    private void readEverySection(String courseId) {
        List<Integer> orders = contents.findById(courseId).orElseThrow().getSections().stream()
                .map(CourseSection::order).toList();
        readings.save(new CourseReading(CourseReading.key(userId, courseId), userId, courseId, orders,
                java.time.Instant.now()));
    }

    /**
     * Charge l'examen (nouveau tirage, sections lues au préalable) et renvoie les identifiants des questions
     * tirées, dans l'ordre affiché.
     */
    private List<String> load(String courseId) throws Exception {
        readEverySection(courseId);
        MvcResult loaded = mvc.perform(get("/api/exams/" + courseId).cookie(Sessions.cookie(token)))
                .andExpect(status().isOk()).andReturn();
        List<String> ids = new ArrayList<>();
        json.readTree(loaded.getResponse().getContentAsString()).get("questions")
                .forEach(q -> ids.add(q.get("id").asText()));
        return ids;
    }

    /** Charge l'examen puis répond aux questions tirées : les {@code correct} premières justes, les autres fausses. */
    private Map<String, String> answers(String courseId, int correct) throws Exception {
        return answersFor(courseId, load(courseId), correct);
    }

    private Map<String, String> answersFor(String courseId, List<String> questionIds, int correct) {
        Map<String, String> answers = new LinkedHashMap<>();
        int i = 0;
        for (String id : questionIds) {
            ExamDefinition.Question q = catalog.find(courseId).orElseThrow().questions().stream()
                    .filter(x -> x.id().equals(id)).findFirst().orElseThrow();
            String right = q.isShortAnswer() ? "  `" + q.acceptedAnswers().get(0).toUpperCase() + "`. " : q.correctOptionId();
            String wrong = q.isShortAnswer() ? "something else entirely" : q.options().stream()
                    .map(ExamDefinition.Option::id).filter(o -> !o.equals(q.correctOptionId())).findFirst()
                    .orElseThrow();
            answers.put(q.id(), i++ < correct ? right : wrong);
        }
        return answers;
    }

    /** Fait comme si le délai après un échec (story #23) était écoulé : les tentatives sont vieillies d'autant. */
    private void waitOutRetryDelay() {
        attempts.saveAll(attempts.findAll().stream().map(a -> new ExamAttempt(a.id(), a.userId(), a.courseId(),
                a.attemptedAt().minus(ExamHistory.RETRY_DELAY), a.correct(), a.total(), a.scorePercent(),
                a.passed(), a.missedQuestionIds(), a.questionIds(), a.answers(), a.askedQuestions())).toList());
    }

    /** Réponses justes aux premières questions de la banque, SANS charger l'examen (cours verrouillé). */
    private Map<String, String> unloadedAnswers(String courseId) {
        return answersFor(courseId, catalog.find(courseId).orElseThrow().questions().stream()
                .limit(ExamDefinition.QUESTIONS_PER_ATTEMPT).map(ExamDefinition.Question::id).toList(), 4);
    }

    @Test
    void everyCourseOfTheRoadmapHasAnEnglishExam() {
        courses.findAll().forEach(c -> {
            ExamDefinition exam = catalog.find(c.getId()).orElse(null);
            assertThat(exam).as("exam of " + c.getId()).isNotNull();
            // Story #115 : MÊME texte et MÊME contrôle que l'administration en ligne (ExamBankAdmin.englishIssues).
            assertThat(EnglishText.issues(c.getId(), "exam", ExamBankAdmin.englishTextOf(exam.questions()), false))
                    .as("exam of " + c.getId()).isEmpty();
        });
    }

    @Test
    void theExamIsServedWithoutItsAnswers() throws Exception {
        readEverySection("python-basics");
        mvc.perform(get("/api/exams/python-basics").cookie(Sessions.cookie(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.courseId").value("python-basics"))
                .andExpect(jsonPath("$.courseTitle").isNotEmpty())
                .andExpect(jsonPath("$.passThresholdPercent").value(ExamService.PASS_THRESHOLD_PERCENT))
                .andExpect(jsonPath("$.questions", Matchers.hasSize(ExamDefinition.QUESTIONS_PER_ATTEMPT)))
                .andExpect(jsonPath("$.questionBankSize").value(
                        catalog.find("python-basics").orElseThrow().questions().size()))
                .andExpect(jsonPath("$.questions[?(@.type == 'CHOICE')].options[0].label",
                        Matchers.everyItem(Matchers.not(Matchers.emptyString()))))
                .andExpect(jsonPath("$.questions[0].correctOptionId").doesNotExist())
                .andExpect(jsonPath("$.questions[0].explanation").doesNotExist());
    }

    // --- Story #22 : lecture complète, 5 à 10 questions, choix et réponses courtes ---

    /** Ouverture d'une section (PUT /api/progress/{id}) : seule route qui marque une section lue (story #94). */
    private org.springframework.test.web.servlet.RequestBuilder openSection(String courseId, int section) {
        return put("/api/progress/" + courseId).cookie(Sessions.cookie(token))
                .contentType(MediaType.APPLICATION_JSON).content("{\"section\":" + section + "}");
    }

    @Test
    void theExamOpensOnlyOnceEverySectionHasBeenRead() throws Exception {
        List<CourseSection> sections = contents.findById("python-basics").orElseThrow().getSections();
        assertThat(sections).hasSizeGreaterThanOrEqualTo(3);
        mvc.perform(get("/api/exams/python-basics").cookie(Sessions.cookie(token)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Read every section of the course before taking the exam."))
                .andExpect(jsonPath("$.unreadSections", Matchers.hasSize(sections.size())))
                .andExpect(jsonPath("$.unreadSections[0].order").value(sections.get(0).order()))
                .andExpect(jsonPath("$.unreadSections[0].title").value(sections.get(0).title()))
                .andExpect(jsonPath("$.missingPrerequisites").doesNotExist());
        // Pas de tirage : un envoi est refusé (409) sans rien enregistrer.
        submit("python-basics", unloadedAnswers("python-basics")).andExpect(status().isConflict());

        for (int i = 0; i < sections.size() - 1; i++) {
            mvc.perform(openSection("python-basics", sections.get(i).order()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.readSections", Matchers.hasSize(i + 1)))
                    .andExpect(jsonPath("$.totalSections").value(sections.size()))
                    .andExpect(jsonPath("$.allSectionsRead").value(false));
        }
        int last = sections.get(sections.size() - 1).order();
        mvc.perform(get("/api/exams/python-basics").cookie(Sessions.cookie(token)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.unreadSections[*].order", Matchers.contains(last)));
        // Lecture idempotente.
        for (int i = 0; i < 2; i++) {
            mvc.perform(openSection("python-basics", last))
                    .andExpect(jsonPath("$.readSections", Matchers.hasSize(sections.size())))
                    .andExpect(jsonPath("$.allSectionsRead").value(true));
        }
        mvc.perform(get("/api/courses/python-basics").cookie(Sessions.cookie(token)))
                .andExpect(jsonPath("$.readSections", Matchers.hasSize(sections.size())));
        mvc.perform(get("/api/exams/python-basics").cookie(Sessions.cookie(token))).andExpect(status().isOk());
        assertThat(attempts.findAll()).isEmpty();
    }

    @Test
    void readingASectionIsCheckedLikeTheCourse() throws Exception {
        mvc.perform(openSection("python-basics", 999))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Section not found."));
        mvc.perform(openSection("ml-fundamentals", 1)).andExpect(status().isForbidden());
        mvc.perform(openSection("nope", 1)).andExpect(status().isNotFound());
        mvc.perform(put("/api/progress/python-basics").contentType(MediaType.APPLICATION_JSON)
                .content("{\"section\":1}")).andExpect(status().isUnauthorized());
        assertThat(readings.findAll()).isEmpty();
    }

    @Test
    void aValidatedCourseKeepsItsExamOpenForReviews() throws Exception {
        progress.save(new CourseProgress(userId, "python-basics", ProgressStatus.VALIDATED, java.time.Instant.now()));
        mvc.perform(get("/api/exams/python-basics").cookie(Sessions.cookie(token))).andExpect(status().isOk());
    }

    @Test
    void anAttemptMixesMultipleChoiceAndShortAnswerQuestions() throws Exception {
        assertThat(ExamDefinition.QUESTIONS_PER_ATTEMPT).isBetween(ExamDefinition.MIN_QUESTIONS_PER_ATTEMPT,
                ExamDefinition.MAX_QUESTIONS_PER_ATTEMPT);
        readEverySection("python-basics");
        MvcResult loaded = mvc.perform(get("/api/exams/python-basics").cookie(Sessions.cookie(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.questions", Matchers.hasSize(Matchers.allOf(
                        Matchers.greaterThanOrEqualTo(5), Matchers.lessThanOrEqualTo(10)))))
                .andExpect(jsonPath("$.questions[?(@.type == 'CHOICE')]").isNotEmpty())
                // Story #38 : une affirmation vrai/faux par passage, options True/False sans la bonne réponse.
                .andExpect(jsonPath("$.questions[?(@.type == 'TRUE_FALSE')]", Matchers.hasSize(1)))
                .andExpect(jsonPath("$.questions[?(@.type == 'TRUE_FALSE')].options[*].id",
                        Matchers.containsInAnyOrder("true", "false")))
                .andExpect(jsonPath("$.questions[?(@.type == 'SHORT_ANSWER')].maxAnswerLength",
                        Matchers.everyItem(Matchers.is(ExamDefinition.MAX_SHORT_ANSWER_LENGTH))))
                .andExpect(jsonPath("$.questions[?(@.type == 'SHORT_ANSWER')].options[*]").isEmpty())
                .andExpect(jsonPath("$..acceptedAnswers").isEmpty())
                .andExpect(jsonPath("$..correctOptionId").isEmpty())
                // Story #27 : la correction (explication, section liée) n'est connue qu'après la soumission.
                .andExpect(jsonPath("$.questions[*].explanation").isEmpty())
                .andExpect(jsonPath("$.questions[*].section").isEmpty())
                .andExpect(jsonPath("$.corrections").doesNotExist())
                .andReturn();
        List<String> ids = new ArrayList<>();
        List<String> shortIds = new ArrayList<>();
        json.readTree(loaded.getResponse().getContentAsString()).get("questions").forEach(q -> {
            ids.add(q.get("id").asText());
            if ("SHORT_ANSWER".equals(q.get("type").asText())) {
                shortIds.add(q.get("id").asText());
            }
        });
        assertThat(shortIds).isNotEmpty();
        // Toutes justes : la réponse courte est comparée sans tenir compte de la casse ni des accents graves.
        MvcResult graded = submit("python-basics", answersFor("python-basics", ids, ids.size()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.correct").value(ids.size()))
                .andExpect(jsonPath("$.scorePercent").value(100))
                .andReturn();
        String shortId = shortIds.get(0);
        ExamDefinition.Question q = catalog.find("python-basics").orElseThrow().questions().stream()
                .filter(x -> x.id().equals(shortId)).findFirst().orElseThrow();
        com.fasterxml.jackson.databind.JsonNode correction = null;
        for (com.fasterxml.jackson.databind.JsonNode c : json.readTree(graded.getResponse().getContentAsString())
                .get("corrections")) {
            if (c.get("questionId").asText().equals(shortId)) {
                correction = c;
            }
        }
        assertThat(correction).isNotNull();
        assertThat(correction.get("expectedAnswer").asText()).isEqualTo(q.acceptedAnswers().get(0));
        assertThat(correction.get("correctOptionId").isNull()).isTrue();
        assertThat(correction.get("correct").asBoolean()).isTrue();
    }

    @Test
    void aBlankShortAnswerIsRejected() throws Exception {
        List<String> ids = load("python-basics");
        Map<String, String> answers = answersFor("python-basics", ids, ids.size());
        String shortId = ids.stream().filter(id -> catalog.find("python-basics").orElseThrow().questions().stream()
                .anyMatch(q -> q.id().equals(id) && q.isShortAnswer())).findFirst().orElseThrow();
        answers.put(shortId, "   ");
        submit("python-basics", answers).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors." + shortId).value("Please type a short answer."));
        answers.put(shortId, "x".repeat(ExamDefinition.MAX_SHORT_ANSWER_LENGTH + 1));
        submit("python-basics", answers).andExpect(status().isBadRequest());
        assertThat(attempts.findAll()).isEmpty();
    }

    @Test
    void lockedUnknownOrAnonymousAccessIsRejected() throws Exception {
        mvc.perform(get("/api/exams/ml-fundamentals").cookie(Sessions.cookie(token)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.missingPrerequisites").isNotEmpty());
        submit("ml-fundamentals", unloadedAnswers("ml-fundamentals")).andExpect(status().isForbidden());
        mvc.perform(get("/api/exams/nope").cookie(Sessions.cookie(token)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Course not found."));
        mvc.perform(get("/api/exams/python-basics")).andExpect(status().isUnauthorized());
        assertThat(progress.findByUserId(userId)).isEmpty();
    }

    @Test
    void incompleteAnswersAreRejected() throws Exception {
        Map<String, String> answers = answers("python-basics", 4);
        answers.remove(answers.keySet().iterator().next());
        submit("python-basics", answers).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid exam answers."))
                .andExpect(jsonPath("$.errors").isNotEmpty());
        assertThat(progress.findByUserId(userId)).isEmpty();
    }

    @Test
    void aFailedExamDoesNotValidateTheCourse() throws Exception {
        submit("python-basics", answers("python-basics", 2)).andExpect(status().isOk())
                .andExpect(jsonPath("$.passed").value(false))
                .andExpect(jsonPath("$.correct").value(2))
                .andExpect(jsonPath("$.corrections[3].correct").value(false))
                .andExpect(jsonPath("$.corrections[3].explanation").isNotEmpty())
                .andExpect(jsonPath("$.validation").doesNotExist());
        assertThat(progress.findByUserId(userId)).isEmpty();
    }

    /**
     * Story #113 : la correction n'est plus gardée seulement par l'onglet : les réponses données sont enregistrées
     * dans la tentative et GET /api/exams/{id}/attempts/latest la réaffiche (autre onglet, navigateur rouvert),
     * identique à celle renvoyée à l'envoi, sans nouveau tirage.
     */
    @Test
    void theLatestCorrectionIsServedFromTheRecordedAnswers() throws Exception {
        mvc.perform(get("/api/exams/python-basics/attempts/latest").cookie(Sessions.cookie(token)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("No exam correction to show."));
        List<String> asked = load("python-basics");
        Map<String, String> given = answersFor("python-basics", asked, 2);
        com.fasterxml.jackson.databind.JsonNode graded = json.readTree(submit("python-basics", given)
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

        ExamAttempt recorded = attempts.findAll().get(0);
        assertThat(recorded.answers()).extracting(ExamAttempt.GivenAnswer::questionId)
                .containsExactlyElementsOf(asked);
        long drawsBefore = draws.count();

        com.fasterxml.jackson.databind.JsonNode latest = json.readTree(mvc.perform(
                        get("/api/exams/python-basics/attempts/latest").cookie(Sessions.cookie(token)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(draws.count()).isEqualTo(drawsBefore); // aucun nouveau tirage
        List<String> shown = new ArrayList<>();
        latest.at("/exam/questions").forEach(q -> shown.add(q.get("id").asText()));
        assertThat(shown).containsExactlyElementsOf(asked);
        // options servies pour les questions à choix (l'ordre est tiré au hasard : la 1re peut être à réponse courte)
        List<Integer> optionCounts = new ArrayList<>();
        latest.at("/exam/questions").forEach(q -> {
            if (!"SHORT_ANSWER".equals(q.path("type").asText())) optionCounts.add(q.path("options").size());
        });
        assertThat(optionCounts).isNotEmpty().allSatisfy(n -> assertThat(n).isPositive());
        assertThat(latest.at("/exam/courseTitle").asText()).isNotBlank();
        assertThat(latest.at("/result/corrections")).isEqualTo(graded.get("corrections"));
        assertThat(latest.at("/result/correct").asInt()).isEqualTo(2);
        assertThat(latest.at("/result/passed").asBoolean()).isFalse();
        assertThat(latest.at("/result/history/attempts").asInt()).isEqualTo(1);
        assertThat(latest.at("/attemptedAt").isTextual()).isTrue();
        for (String id : asked) {
            String expected = given.get(id).strip();
            assertThat(latest.at("/answers/" + id).asText()).isEqualTo(expected);
        }
        assertThat(latest.at("/questionsSource").asText()).isEqualTo("FROZEN");

        // Story #157 : tentative ANTÉRIEURE à la copie figée => questions reconstituées par le journal des versions.
        ExamDefinition bankNow = examBank.find("python-basics").orElseThrow();
        java.time.Instant before = recorded.attemptedAt().minus(java.time.Duration.ofDays(1));
        // journal jamais effacé : versions laissées par d'autres tests du contexte partagé retirées pour ces questions
        revisionJournal.deleteAll(revisionJournal.findByQuestionKeyIn(
                asked.stream().map(id -> "python-basics:" + id).toList()));
        bankNow.questions().stream().filter(q -> asked.contains(q.id())).forEach(q -> revisionJournal.save(
                ExamQuestionRevision.of(ExamQuestion.of("python-basics", 0, q), ExamQuestionRevision.Origin.FILE,
                        before)));
        attempts.saveAll(attempts.findAll().stream().map(a -> new ExamAttempt(a.id(), a.userId(), a.courseId(),
                a.attemptedAt(), a.correct(), a.total(), a.scorePercent(), a.passed(), a.missedQuestionIds(),
                a.questionIds(), a.answers())).toList());
        com.fasterxml.jackson.databind.JsonNode rebuilt = json.readTree(mvc.perform(
                        get("/api/exams/python-basics/attempts/latest").cookie(Sessions.cookie(token)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(rebuilt.at("/questionsSource").asText()).isEqualTo("JOURNAL");
        assertThat(rebuilt.at("/result/corrections")).isEqualTo(graded.get("corrections"));

        // Tentative antérieure à l'enregistrement des réponses : rien à réafficher.
        attempts.saveAll(attempts.findAll().stream().map(a -> new ExamAttempt(a.id(), a.userId(), a.courseId(),
                a.attemptedAt(), a.correct(), a.total(), a.scorePercent(), a.passed(), a.missedQuestionIds(),
                a.questionIds())).toList());
        mvc.perform(get("/api/exams/python-basics/attempts/latest").cookie(Sessions.cookie(token)))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/exams/python-basics/attempts/latest")).andExpect(status().isUnauthorized());
    }

    @org.springframework.beans.factory.annotation.Autowired
    private com.learnai.course.CourseReviews courseReviews;

    /** Story #39 : chaque correction renvoie vers la section du cours qui enseigne la notion (numéro + titre). */
    @Test
    void everyCorrectionLinksToTheCourseSectionOfItsQuestion() throws Exception {
        assertThat(courseReviews).isNotNull();
        Map<Integer, String> titles = Map.of(1, "Why Python for AI engineering", 2, "Variables and types",
                3, "Control flow", 4, "Functions");
        MvcResult graded = submit("python-basics", answers("python-basics", 2)).andExpect(status().isOk())
                .andExpect(jsonPath("$.passed").value(false))
                .andReturn();
        Map<String, ExamDefinition.Question> bank = new java.util.HashMap<>();
        catalog.find("python-basics").orElseThrow().questions().forEach(q -> bank.put(q.id(), q));
        int failed = 0;
        for (com.fasterxml.jackson.databind.JsonNode c : json.readTree(graded.getResponse().getContentAsString())
                .get("corrections")) {
            ExamDefinition.Question q = bank.get(c.get("questionId").asText());
            assertThat(c.get("answer").asText()).isNotBlank();
            assertThat(c.get("explanation").asText()).isEqualTo(q.explanation());
            assertThat(c.get("section").get("order").asInt()).isEqualTo(q.section());
            assertThat(c.get("section").get("title").asText()).isEqualTo(titles.get(q.section()));
            // story #101 : confirmé par un expert seulement si le registre de relecture le dit pour ce contenu
            assertThat(c.get("section").get("confirmed").asBoolean()).isEqualTo(courseReviews.sectionLinkConfirmed(
                    "python-basics", q.id(), q.prompt(), q.section(), titles.get(q.section())));
            failed += c.get("correct").asBoolean() ? 0 : 1;
        }
        assertThat(failed).isEqualTo(3);
    }

    @Test
    void aPassedExamValidatesTheStartedCourse() throws Exception {
        mvc.perform(post("/api/courses/python-basics/start").cookie(Sessions.cookie(token)))
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"));
        String startedId = progress.findByUserIdAndCourseId(userId, "python-basics").orElseThrow().getId();

        submit("python-basics", answers("python-basics", 4)).andExpect(status().isOk())
                .andExpect(jsonPath("$.passed").value(true))
                .andExpect(jsonPath("$.validation.courseId").value("python-basics"))
                .andExpect(jsonPath("$.validation.stepValidated").value(false))
                .andExpect(jsonPath("$.validation.unlockedSteps", Matchers.hasSize(0)));

        CourseProgress stored = progress.findByUserIdAndCourseId(userId, "python-basics").orElseThrow();
        assertThat(stored.getId()).isEqualTo(startedId); // mise à jour du même document
        assertThat(stored.getStatus()).isEqualTo(ProgressStatus.VALIDATED);
        mvc.perform(get("/api/roadmap").cookie(Sessions.cookie(token)))
                .andExpect(jsonPath("$.steps[0].courses[0].status").value("VALIDATED"))
                .andExpect(jsonPath("$.progress.validatedCourses").value(1));
    }

    @Test
    void passingTheLastExamOfAModuleUnlocksItsDependents() throws Exception {
        for (String c : new String[]{"python-basics", "python-data-structures", "python-oop-and-modules"}) {
            submit(c, answers(c, 4)).andExpect(jsonPath("$.passed").value(true));
        }
        submit("python-numpy-pandas", answers("python-numpy-pandas", 4))
                .andExpect(jsonPath("$.validation.stepValidated").value(true))
                .andExpect(jsonPath("$.validation.unlockedSteps[*].id", Matchers.contains("mathematics")));
    }

    // --- Déverrouillage progressif des modules (story #54) ---

    /** Toutes les routes de contenu d'un cours, appelées comme par une URL saisie directement. */
    private void expectEveryContentRouteForbidden(String courseId) throws Exception {
        mvc.perform(get("/api/courses/" + courseId).cookie(Sessions.cookie(token)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.missingPrerequisites").isNotEmpty());
        mvc.perform(get("/api/courses/" + courseId + "/takeaways").cookie(Sessions.cookie(token)))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/courses/" + courseId + "/start").cookie(Sessions.cookie(token)))
                .andExpect(status().isForbidden());
        mvc.perform(put("/api/progress/" + courseId).cookie(Sessions.cookie(token))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"section\":1}"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/exams/" + courseId).cookie(Sessions.cookie(token)))
                .andExpect(status().isForbidden());
        submit(courseId, unloadedAnswers(courseId)).andExpect(status().isForbidden());
    }

    @Test
    void aLockedModuleRefusesDirectAccessUntilTheLastExamOfItsPrerequisiteIsPassed() throws Exception {
        expectEveryContentRouteForbidden("math-linear-algebra");
        String[] python = {"python-basics", "python-data-structures", "python-oop-and-modules"};
        for (String c : python) {
            submit(c, answers(c, 4)).andExpect(jsonPath("$.passed").value(true))
                    .andExpect(jsonPath("$.validation.unlockedSteps", Matchers.hasSize(0)));
        }
        expectEveryContentRouteForbidden("math-linear-algebra");

        submit("python-numpy-pandas", answers("python-numpy-pandas", 4))
                .andExpect(jsonPath("$.passed").value(true))
                .andExpect(jsonPath("$.validation.stepValidated").value(true))
                .andExpect(jsonPath("$.validation.unlockedSteps[*].id", Matchers.contains("mathematics")));

        // Visible immédiatement : la roadmap et l'accès direct au cours reflètent le déblocage.
        mvc.perform(get("/api/roadmap").cookie(Sessions.cookie(token)))
                .andExpect(jsonPath("$.steps[0].status").value("VALIDATED"))
                .andExpect(jsonPath("$.steps[1].status").value("AVAILABLE"))
                .andExpect(jsonPath("$.steps[1].courses[0].status").value("AVAILABLE"))
                .andExpect(jsonPath("$.steps[2].status").value("LOCKED"));
        mvc.perform(get("/api/courses/math-linear-algebra").cookie(Sessions.cookie(token)))
                .andExpect(status().isOk());
        // Machine learning requiert aussi les mathématiques : toujours verrouillé.
        expectEveryContentRouteForbidden("ml-fundamentals");
    }

    @Test
    void aModuleIsNotValidatedWhileOneOfItsExamsIsBelowSeventyPercent() throws Exception {
        for (String c : new String[]{"python-basics", "python-data-structures", "python-oop-and-modules"}) {
            submit(c, answers(c, 5)).andExpect(jsonPath("$.passed").value(true));
        }
        submit("python-numpy-pandas", answers("python-numpy-pandas", 3))
                .andExpect(jsonPath("$.scorePercent").value(60))
                .andExpect(jsonPath("$.passed").value(false))
                .andExpect(jsonPath("$.validation").doesNotExist());
        mvc.perform(get("/api/roadmap").cookie(Sessions.cookie(token)))
                .andExpect(jsonPath("$.steps[0].status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.steps[1].status").value("LOCKED"));
        expectEveryContentRouteForbidden("math-linear-algebra");
    }

    @Test
    void aStartedCourseOfALockedModuleIsRefusedToo() throws Exception {
        // Progression antérieure (prérequis ajoutés depuis, positionnement repassé…) : le module reste verrouillé.
        progress.save(new CourseProgress(userId, "ml-fundamentals", ProgressStatus.STARTED, java.time.Instant.now()));
        mvc.perform(get("/api/roadmap").cookie(Sessions.cookie(token)))
                .andExpect(jsonPath("$.steps[2].status").value("LOCKED"))
                .andExpect(jsonPath("$.steps[2].courses[0].status").value("LOCKED"))
                .andExpect(jsonPath("$.resume").doesNotExist());
        expectEveryContentRouteForbidden("ml-fundamentals");
        assertThat(progress.findByUserIdAndCourseId(userId, "ml-fundamentals").orElseThrow().getStatus())
                .isEqualTo(ProgressStatus.STARTED);
    }

    // --- Tentatives conservées, historique, répétition espacée ---

    @Test
    void everyGradedSubmissionIsRecordedAndReturnedWithTheHistory() throws Exception {
        submit("python-basics", answers("python-basics", 1)).andExpect(status().isOk())
                .andExpect(jsonPath("$.passed").value(false))
                .andExpect(jsonPath("$.history.attempts").value(1))
                .andExpect(jsonPath("$.history.nextReviewAt").doesNotExist());
        waitOutRetryDelay();
        submit("python-basics", answers("python-basics", 5)).andExpect(status().isOk())
                .andExpect(jsonPath("$.passed").value(true))
                .andExpect(jsonPath("$.history.attempts").value(2))
                .andExpect(jsonPath("$.history.passedAttempts").value(1))
                .andExpect(jsonPath("$.history.bestScorePercent").value(100))
                .andExpect(jsonPath("$.history.lastScorePercent").value(100))
                .andExpect(jsonPath("$.history.averageScorePercent").value(60))
                .andExpect(jsonPath("$.history.reviewLevel").value(1))
                .andExpect(jsonPath("$.history.nextReviewAt").isNotEmpty())
                .andExpect(jsonPath("$.history.reviewDue").value(false))
                .andExpect(jsonPath("$.history.recent[0].scorePercent").value(100))
                .andExpect(jsonPath("$.history.recent[1].scorePercent").value(20));

        assertThat(attempts.findByUserIdAndCourseIdOrderByAttemptedAtAsc(userId, "python-basics"))
                .extracting(ExamAttempt::passed).containsExactly(false, true);
        mvc.perform(get("/api/exams/python-basics/attempts").cookie(Sessions.cookie(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attempts").value(2));
        mvc.perform(get("/api/exams/python-basics").cookie(Sessions.cookie(token)))
                .andExpect(jsonPath("$.history.attempts").value(2));
        mvc.perform(get("/api/exams/nope/attempts").cookie(Sessions.cookie(token)))
                .andExpect(status().isNotFound());
    }

    // --- Seuil de validation et nouvelle tentative (story #23) ---

    @Test
    void threeCorrectAnswersOutOfFiveAreBelowTheEightyPercentThreshold() throws Exception {
        submit("python-basics", answers("python-basics", 3)).andExpect(status().isOk())
                .andExpect(jsonPath("$.scorePercent").value(60))
                .andExpect(jsonPath("$.passThresholdPercent").value(80))
                .andExpect(jsonPath("$.passed").value(false))
                .andExpect(jsonPath("$.validation").doesNotExist());
        assertThat(progress.findByUserId(userId)).isEmpty();
    }

    @Test
    void aFailedExamCanBeRetakenOnlyThirtyMinutesLater() throws Exception {
        submit("python-basics", answers("python-basics", 2)).andExpect(status().isOk())
                .andExpect(jsonPath("$.passed").value(false))
                .andExpect(jsonPath("$.history.retryAvailableAt").isNotEmpty())
                .andExpect(jsonPath("$.history.retryDelaySeconds").value(1800)); // story #42 : 30 min
        java.time.Instant failedAt = attempts.findAll().get(0).attemptedAt();

        String retryAfter = mvc.perform(get("/api/exams/python-basics").cookie(Sessions.cookie(token)))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.message").value("Please wait before retaking this exam: review the course in the meantime."))
                .andExpect(jsonPath("$.retryAvailableAt").value(failedAt.plus(ExamHistory.RETRY_DELAY).toString()))
                .andExpect(jsonPath("$.errors").isEmpty())
                .andReturn().getResponse().getHeader("Retry-After");
        assertThat(Long.parseLong(retryAfter)).isBetween(1700L, 1800L);
        assertThat(draws.findAll()).isEmpty(); // aucun tirage pendant le délai
        // L'historique reste consultable et annonce la fin du délai.
        mvc.perform(get("/api/exams/python-basics/attempts").cookie(Sessions.cookie(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.retryAvailableAt").value(failedAt.plus(ExamHistory.RETRY_DELAY).toString()))
                .andExpect(jsonPath("$.recent[0].attemptedAt").isNotEmpty())
                .andExpect(jsonPath("$.recent[0].scorePercent").value(40));

        waitOutRetryDelay();
        mvc.perform(get("/api/exams/python-basics").cookie(Sessions.cookie(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.history.retryAvailableAt").doesNotExist());
    }

    /**
     * Story #58 (acceptation de bout en bout) : après un échec, chaque question montre la réponse donnée, la bonne
     * réponse, l'explication et la section du cours ; une nouvelle tentative est refusée jusqu'à la dernière seconde
     * des 30 minutes puis acceptée avec un NOUVEAU tirage ; l'historique garde les deux scores.
     */
    @Test
    void storyFiftyEightCorrectionThenRetryAfterExactlyThirtyMinutesWithANewDrawAndHistory() throws Exception {
        // Story #145 : horloge du service FIGÉE => bornes exactes, quel que soit le temps réel écoulé entre requêtes.
        java.time.Instant start = java.time.Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS);
        com.learnai.support.MutableClock clock = new com.learnai.support.MutableClock(start);
        java.time.Clock previous = examService.useClock(clock);
        try {
            storyFiftyEight(clock, start);
        } finally {
            examService.useClock(previous);
        }
    }

    private void storyFiftyEight(com.learnai.support.MutableClock clock, java.time.Instant start) throws Exception {
        List<String> first = load("python-basics");
        MvcResult graded = submit("python-basics", answersFor("python-basics", first, 2)).andExpect(status().isOk())
                .andExpect(jsonPath("$.passed").value(false)).andReturn();
        com.fasterxml.jackson.databind.JsonNode corrections = json.readTree(graded.getResponse().getContentAsString())
                .get("corrections");
        assertThat(corrections).hasSize(ExamDefinition.QUESTIONS_PER_ATTEMPT);
        Set<String> missed = new HashSet<>();
        corrections.forEach(c -> {
            assertThat(c.get("answer").asText()).isNotBlank();            // ma réponse
            assertThat(c.get("expectedAnswer").asText()).isNotBlank();    // la bonne réponse
            assertThat(c.get("explanation").asText()).isNotBlank();       // l'explication
            assertThat(c.get("section").get("order").asInt()).isPositive(); // la section à relire
            if (!c.get("correct").asBoolean()) {
                missed.add(c.get("questionId").asText());
            }
        });
        assertThat(missed).hasSize(3);

        assertThat(attempts.findAll()).allMatch(a -> a.attemptedAt().equals(start));
        // Une seconde avant la fin des 30 minutes : toujours refusé, aucun tirage ; fin annoncée = 30 min pile.
        clock.advance(ExamHistory.RETRY_DELAY.minusSeconds(1));
        mvc.perform(get("/api/exams/python-basics").cookie(Sessions.cookie(token)))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "1"))
                .andExpect(jsonPath("$.retryAvailableAt").value(start.plus(ExamHistory.RETRY_DELAY).toString()));
        assertThat(draws.findAll()).isEmpty();
        // Une milliseconde avant : encore refusé (borne exacte).
        clock.advance(java.time.Duration.ofMillis(999));
        mvc.perform(get("/api/exams/python-basics").cookie(Sessions.cookie(token)))
                .andExpect(status().isTooManyRequests());
        // 30 minutes pile : nouveau tirage, avec des questions jamais posées.
        clock.advance(java.time.Duration.ofMillis(1));
        List<String> second = load("python-basics");
        assertThat(second).hasSize(ExamDefinition.QUESTIONS_PER_ATTEMPT).isNotEqualTo(first);
        assertThat(second.stream().filter(q -> !first.contains(q)).count()).isGreaterThanOrEqualTo(
                ExamDefinition.QUESTIONS_PER_ATTEMPT - ExamService.immediateRecalls(ExamDefinition.QUESTIONS_PER_ATTEMPT));
        assertThat(second.stream().filter(first::contains)).allMatch(missed::contains); // seules les ratées reviennent

        submit("python-basics", answersFor("python-basics", second, 5)).andExpect(status().isOk())
                .andExpect(jsonPath("$.passed").value(true));
        mvc.perform(get("/api/exams/python-basics/attempts").cookie(Sessions.cookie(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attempts").value(2))
                .andExpect(jsonPath("$.recent[0].scorePercent").value(100))
                .andExpect(jsonPath("$.recent[1].scorePercent").value(40));
    }

    @Test
    void aSecondSubmissionOfTheSameDrawRightAfterAFailureIsRefused() throws Exception {
        List<String> drawn = load("python-basics");
        // Deux onglets envoient le même tirage : le premier échoue, le second arrive pendant le délai.
        ExamDraw draw = draws.findAll().get(0);
        submit("python-basics", answersFor("python-basics", drawn, 1)).andExpect(status().isOk());
        draws.save(draw);
        submit("python-basics", answersFor("python-basics", drawn, 5)).andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.retryAvailableAt").isNotEmpty());
        assertThat(attempts.findAll()).hasSize(1);
        assertThat(progress.findByUserId(userId)).isEmpty();
    }

    @Test
    void aPassedExamCanBeRetakenRightAway() throws Exception {
        submit("python-basics", answers("python-basics", 4)).andExpect(jsonPath("$.passed").value(true))
                .andExpect(jsonPath("$.history.retryAvailableAt").doesNotExist());
        assertThat(load("python-basics")).hasSize(ExamDefinition.QUESTIONS_PER_ATTEMPT);
    }

    @Test
    void questionsAndOptionsAreShuffledAtEveryAttempt() throws Exception {
        readEverySection("python-basics");
        Set<List<String>> orders = new HashSet<>();
        Set<String> optionOrders = new HashSet<>();
        for (int i = 0; i < 15; i++) {
            com.fasterxml.jackson.databind.JsonNode exam = json.readTree(mvc.perform(get("/api/exams/python-basics")
                    .cookie(Sessions.cookie(token))).andExpect(status().isOk()).andReturn().getResponse()
                    .getContentAsString());
            List<String> ids = new ArrayList<>();
            exam.get("questions").forEach(q -> {
                ids.add(q.get("id").asText());
                List<String> options = new ArrayList<>();
                q.get("options").forEach(o -> options.add(o.get("id").asText()));
                if (!options.isEmpty()) {
                    optionOrders.add(q.get("id").asText() + ":" + String.join(",", options));
                }
            });
            orders.add(ids);
        }
        assertThat(orders).hasSizeGreaterThan(1);
        Map<String, Long> perQuestion = new java.util.HashMap<>();
        optionOrders.forEach(o -> perQuestion.merge(o.substring(0, o.indexOf(':')), 1L, Long::sum));
        assertThat(perQuestion.values()).anyMatch(n -> n > 1); // une même question, options dans un autre ordre
    }

    @Test
    void invalidOrLockedSubmissionsAreNotRecorded() throws Exception {
        submit("ml-fundamentals", unloadedAnswers("ml-fundamentals")).andExpect(status().isForbidden());
        load("python-basics");
        submit("python-basics", Map.of("x", "y")).andExpect(status().isBadRequest());
        assertThat(attempts.findAll()).isEmpty();
    }

    /**
     * Story #42/#125 : après un échec, la tentative suivante repose TOUT DE SUITE les questions ratées (rappel
     * actif, au plus la moitié du passage) puis des questions différentes ; l'historique est conservé.
     */
    @Test
    void aRetakeAfterAFailureBringsBackTheMissedQuestionsFirstThenDifferentOnes() throws Exception {
        List<String> first = load("python-basics");
        submit("python-basics", answersFor("python-basics", first, 3)).andExpect(status().isOk()); // 4e, 5e ratées
        Set<String> missed = Set.of(first.get(3), first.get(4));
        waitOutRetryDelay();
        for (int i = 0; i < 5; i++) {
            com.fasterxml.jackson.databind.JsonNode exam = json.readTree(mvc.perform(get("/api/exams/python-basics")
                    .cookie(Sessions.cookie(token))).andExpect(status().isOk())
                    .andExpect(jsonPath("$.repeatedQuestions").value(0))
                    .andExpect(jsonPath("$.recalledQuestions").value(2))
                    .andExpect(jsonPath("$.history.attempts").value(1))
                    .andReturn().getResponse().getContentAsString());
            List<String> next = new ArrayList<>();
            exam.get("questions").forEach(q -> next.add(q.get("id").asText()));
            assertThat(next).hasSize(ExamDefinition.QUESTIONS_PER_ATTEMPT);
            assertThat(Set.copyOf(next.subList(0, 2))).isEqualTo(missed); // ratées reposées en premier
            assertThat(next.subList(2, next.size())).doesNotContainAnyElementsOf(first);
        }
        List<String> second = load("python-basics");
        submit("python-basics", answersFor("python-basics", second, 5)).andExpect(status().isOk());
        waitOutRetryDelay();
        mvc.perform(get("/api/exams/python-basics").cookie(Sessions.cookie(token))).andExpect(status().isOk())
                .andExpect(jsonPath("$.recalledQuestions").value(0)); // tout réussi : rien à reposer
        mvc.perform(get("/api/exams/python-basics/attempts").cookie(Sessions.cookie(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attempts").value(2))
                .andExpect(jsonPath("$.recent[0].scorePercent").value(100))
                .andExpect(jsonPath("$.recent[1].scorePercent").value(60));
    }

    // --- Banque de questions : tirage conservé, envoi lié au tirage (story #88) ---

    @Test
    void successiveAttemptsDrawFromTheWholeBank() throws Exception {
        int bank = catalog.find("python-basics").orElseThrow().questions().size();
        assertThat(bank).isGreaterThanOrEqualTo(ExamDefinition.MIN_BANK_SIZE);
        Set<String> seen = new HashSet<>();
        for (int attempt = 0; attempt < bank / ExamDefinition.QUESTIONS_PER_ATTEMPT; attempt++) {
            List<String> drawn = load("python-basics");
            assertThat(drawn).hasSize(ExamDefinition.QUESTIONS_PER_ATTEMPT).doesNotHaveDuplicates();
            assertThat(seen).as("all-correct attempts never repeat a question before the bank is used up")
                    .doesNotContainAnyElementsOf(drawn);
            seen.addAll(drawn);
            submit("python-basics", answersFor("python-basics", drawn, drawn.size())).andExpect(status().isOk())
                    .andExpect(jsonPath("$.total").value(ExamDefinition.QUESTIONS_PER_ATTEMPT));
        }
        // Story #57 : banque de 15 questions (9 choix, 3 vrai/faux, 3 réponses courtes) : 3 passages complets disjoints.
        assertThat(seen).hasSize(bank / ExamDefinition.QUESTIONS_PER_ATTEMPT * ExamDefinition.QUESTIONS_PER_ATTEMPT);
        assertThat(attempts.findByUserIdAndCourseIdOrderByAttemptedAtAsc(userId, "python-basics"))
                .allSatisfy(a -> assertThat(a.questionIds()).hasSize(ExamDefinition.QUESTIONS_PER_ATTEMPT));
    }

    @Test
    void aSubmissionMustAnswerTheLatestDrawOnlyOnce() throws Exception {
        // Jamais chargé : 409.
        submit("python-basics", unloadedAnswers("python-basics")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("This exam is no longer current, please reload it."));
        // Rechargé ailleurs (autre onglet) : l'ancien tirage n'est plus valable si les questions diffèrent.
        List<String> first = load("python-basics");
        List<String> second = load("python-basics");
        for (int i = 0; i < 50 && Set.copyOf(second).equals(Set.copyOf(first)); i++) {
            second = load("python-basics"); // tirage au hasard : on veut un autre ensemble de questions
        }
        assertThat(Set.copyOf(second)).isNotEqualTo(Set.copyOf(first));
        submit("python-basics", answersFor("python-basics", first, 4)).andExpect(status().isConflict());
        // Le dernier tirage se corrige une seule fois.
        submit("python-basics", answersFor("python-basics", second, 4)).andExpect(status().isOk());
        submit("python-basics", answersFor("python-basics", second, 4)).andExpect(status().isConflict());
        assertThat(attempts.findAll()).hasSize(1);
        assertThat(draws.findAll()).isEmpty();
    }

    @Test
    void answeringAnUndrawnQuestionIsRejected() throws Exception {
        List<String> drawn = load("python-basics");
        String other = catalog.find("python-basics").orElseThrow().questions().stream()
                .map(ExamDefinition.Question::id).filter(id -> !drawn.contains(id)).findFirst().orElseThrow();
        Map<String, String> answers = answersFor("python-basics", drawn.subList(0, 3), 3);
        answers.putAll(answersFor("python-basics", List.of(other), 1));
        submit("python-basics", answers).andExpect(status().isConflict());
        assertThat(attempts.findAll()).isEmpty();
        assertThat(draws.findAll()).hasSize(1); // le tirage reste valable
    }

    @Test
    void aDueReviewIsListedOnTheRoadmap() throws Exception {
        java.time.Instant longAgo = java.time.Instant.now().minus(java.time.Duration.ofDays(5));
        progress.save(new CourseProgress(userId, "python-basics", ProgressStatus.VALIDATED, longAgo));
        attempts.insert(new ExamAttempt(null, userId, "python-basics", longAgo, 4, 4, 100, true, java.util.List.of()));
        // Tentative antérieure aux échéances de révision : calculée par la migration 010.
        assertThat(scheduleMigration.migrate()).isEqualTo(1);

        mvc.perform(get("/api/roadmap").cookie(Sessions.cookie(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reviews", Matchers.hasSize(1)))
                .andExpect(jsonPath("$.reviews[0].courseId").value("python-basics"))
                .andExpect(jsonPath("$.reviews[0].courseTitle").value("Python Basics"))
                .andExpect(jsonPath("$.reviews[0].lastScorePercent").value(100));

        // Révision faite : plus rien à réviser avant 3 jours.
        submit("python-basics", answers("python-basics", 4)).andExpect(status().isOk())
                .andExpect(jsonPath("$.history.reviewLevel").value(2));
        mvc.perform(get("/api/roadmap").cookie(Sessions.cookie(token)))
                .andExpect(jsonPath("$.reviews", Matchers.hasSize(0)));
        ExamReviewSchedule schedule = schedules.findById(ExamReviewSchedule.key(userId, "python-basics"))
                .orElseThrow();
        assertThat(schedule.reviewLevel()).isEqualTo(2);
        assertThat(schedule.attempts()).isEqualTo(2);
    }

    // --- Story #112 : les questions posées par l'examen programment leurs flashcards (pas de nouvelles cartes) ---

    @Autowired
    private com.learnai.flashcard.ReviewStateRepository reviewStates;

    @Autowired
    private com.learnai.flashcard.FlashcardRepository flashcards;

    @Autowired
    private org.springframework.data.mongodb.core.MongoTemplate mongo;

    private void clearReviewStates() {
        reviewStates.deleteAll();
        mongo.remove(new org.springframework.data.mongodb.core.query.Query(),
                com.learnai.flashcard.FlashcardStateBackups.COLLECTION);
    }

    @Test
    void theQuestionsAskedByAnExamScheduleTheirFlashcardsInsteadOfStayingNew() throws Exception {
        clearReviewStates();
        String course = "python-basics";
        List<String> asked = load(course);
        mvc.perform(post("/api/exams/" + course + "/attempts").cookie(Sessions.cookie(token))
                        .header(com.learnai.user.LearnerTimeZones.HEADER, "Europe/Paris")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("answers", answersFor(course, asked, 4)))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.passed").value(true));

        // Une révision par question posée : juste = GOOD, fausse = AGAIN ; aucune ne consomme le plafond du jour.
        Map<String, com.learnai.flashcard.ReviewState> byCard = new java.util.HashMap<>();
        reviewStates.findByUserIdAndCourseIdIn(userId, List.of(course)).forEach(st -> byCard.put(st.cardId(), st));
        assertThat(byCard.keySet()).containsExactlyInAnyOrderElementsOf(
                asked.stream().map(q -> com.learnai.flashcard.Flashcard.idOf(course, q)).toList());
        for (int i = 0; i < asked.size(); i++) {
            com.learnai.flashcard.ReviewState st = byCard.get(com.learnai.flashcard.Flashcard.idOf(course, asked.get(i)));
            assertThat(st.lastRating()).isEqualTo(i < 4 ? com.learnai.flashcard.Rating.GOOD
                    : com.learnai.flashcard.Rating.AGAIN);
            assertThat(st.introducedAt()).isNull();
        }

        // Le cours validé n'apporte en nouvelles cartes que celles jamais travaillées : banque - questions posées.
        int cardsOfCourse = flashcards.findByCourseIdInAndRetiredAtIsNull(List.of(course)).size();
        MvcResult due = mvc.perform(get("/api/reviews/due").cookie(Sessions.cookie(token)))
                .andExpect(status().isOk()).andReturn();
        com.fasterxml.jackson.databind.JsonNode deck = json.readTree(due.getResponse().getContentAsString());
        int newCards = deck.get("newCount").asInt() + deck.get("newLaterCount").asInt();
        assertThat(newCards).isEqualTo(cardsOfCourse - ExamDefinition.QUESTIONS_PER_ATTEMPT);
        // Story #59 : les cartes des points clés s'y ajoutent (au-delà du plafond : jours suivants, newLaterCount) ;
        // hors elles, un cours validé reste sous le plafond quotidien.
        long takeawayCards = flashcards.findByCourseIdInAndRetiredAtIsNull(List.of(course)).stream()
                .filter(com.learnai.flashcard.Flashcard::takeaway).count();
        assertThat(takeawayCards).isPositive();
        assertThat(newCards - takeawayCards).isLessThan(deck.get("newPerDay").asInt());
        deck.get("cards").forEach(c -> {
            if (c.get("isNew").asBoolean()) {
                assertThat(asked.stream().map(q -> com.learnai.flashcard.Flashcard.idOf(course, q)))
                        .doesNotContain(c.get("id").asText());
            }
        });
        clearReviewStates();
    }

    @Test
    void anInvalidTimeZoneIsRejectedBeforeTheExamIsGraded() throws Exception {
        clearReviewStates();
        List<String> asked = load("python-basics");
        mvc.perform(post("/api/exams/python-basics/attempts").cookie(Sessions.cookie(token))
                        .header(com.learnai.user.LearnerTimeZones.HEADER, "Mars/Olympus")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("answers", answersFor("python-basics", asked, 5)))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.timeZone").exists());
        assertThat(attempts.findAll()).isEmpty();
        assertThat(reviewStates.findByUserIdAndCourseIdIn(userId, List.of("python-basics"))).isEmpty();
    }
}
