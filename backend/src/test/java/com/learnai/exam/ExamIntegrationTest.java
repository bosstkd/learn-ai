package com.learnai.exam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.course.EnglishText;
import com.learnai.progress.CourseProgress;
import com.learnai.progress.CourseProgressRepository;
import com.learnai.roadmap.ProgressStatus;
import com.learnai.roadmap.CourseRepository;
import com.learnai.support.Accounts;
import com.learnai.support.InMemoryMongo;
import com.learnai.support.RecordingMailer;
import com.learnai.support.Sessions;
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
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

/** Dette « Endpoints d'examen absents » : GET/POST /api/courses/{id}/exam, protégés comme le cours. */
@SpringBootTest
@AutoConfigureMockMvc
class ExamIntegrationTest {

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
    private ExamReviewScheduleMigration scheduleMigration;

    @Autowired
    private ExamReviewScheduleRepository schedules;

    private String userId;
    private String token;

    @BeforeEach
    void setUp() throws Exception {
        users.deleteAll();
        progress.deleteAll();
        attempts.deleteAll();
        draws.deleteAll();
        MvcResult registered = Accounts.register(mvc, mailer, "ada@example.com", "secret123456");
        userId = json.readTree(registered.getResponse().getContentAsString()).at("/user/id").asText();
        token = Sessions.token(registered);
    }

    private ResultActions submit(String courseId, Map<String, String> answers) throws Exception {
        return mvc.perform(post("/api/courses/" + courseId + "/exam").cookie(Sessions.cookie(token))
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("answers", answers))));
    }

    /** Charge l'examen (nouveau tirage) et renvoie les identifiants des questions tirées, dans l'ordre affiché. */
    private List<String> load(String courseId) throws Exception {
        MvcResult loaded = mvc.perform(get("/api/courses/" + courseId + "/exam").cookie(Sessions.cookie(token)))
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
            String wrong = q.options().stream().map(ExamDefinition.Option::id)
                    .filter(o -> !o.equals(q.correctOptionId())).findFirst().orElseThrow();
            answers.put(q.id(), i++ < correct ? q.correctOptionId() : wrong);
        }
        return answers;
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
            StringBuilder text = new StringBuilder();
            exam.questions().forEach(q -> {
                text.append(q.prompt()).append('\n').append(q.explanation()).append('\n');
                q.options().forEach(o -> text.append(o.label()).append('\n'));
            });
            assertThat(EnglishText.problems(text.toString(), EnglishText.exceptionsFor(c.getId())))
                    .as("exam of " + c.getId()).isEmpty();
        });
    }

    @Test
    void theExamIsServedWithoutItsAnswers() throws Exception {
        mvc.perform(get("/api/courses/python-basics/exam").cookie(Sessions.cookie(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.courseId").value("python-basics"))
                .andExpect(jsonPath("$.courseTitle").isNotEmpty())
                .andExpect(jsonPath("$.passThresholdPercent").value(ExamService.PASS_THRESHOLD_PERCENT))
                .andExpect(jsonPath("$.questions", Matchers.hasSize(ExamDefinition.QUESTIONS_PER_ATTEMPT)))
                .andExpect(jsonPath("$.questionBankSize").value(
                        catalog.find("python-basics").orElseThrow().questions().size()))
                .andExpect(jsonPath("$.questions[0].options[0].label").isNotEmpty())
                .andExpect(jsonPath("$.questions[0].correctOptionId").doesNotExist())
                .andExpect(jsonPath("$.questions[0].explanation").doesNotExist());
    }

    @Test
    void lockedUnknownOrAnonymousAccessIsRejected() throws Exception {
        mvc.perform(get("/api/courses/ml-fundamentals/exam").cookie(Sessions.cookie(token)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.missingPrerequisites").isNotEmpty());
        submit("ml-fundamentals", unloadedAnswers("ml-fundamentals")).andExpect(status().isForbidden());
        mvc.perform(get("/api/courses/nope/exam").cookie(Sessions.cookie(token)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Course not found."));
        mvc.perform(get("/api/courses/python-basics/exam")).andExpect(status().isUnauthorized());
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

    @Test
    void aPassedExamValidatesTheStartedCourse() throws Exception {
        mvc.perform(post("/api/courses/python-basics/start").cookie(Sessions.cookie(token)))
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"));
        String startedId = progress.findByUserIdAndCourseId(userId, "python-basics").orElseThrow().getId();

        submit("python-basics", answers("python-basics", 3)).andExpect(status().isOk())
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

    // --- Tentatives conservées, historique, répétition espacée ---

    @Test
    void everyGradedSubmissionIsRecordedAndReturnedWithTheHistory() throws Exception {
        submit("python-basics", answers("python-basics", 1)).andExpect(status().isOk())
                .andExpect(jsonPath("$.passed").value(false))
                .andExpect(jsonPath("$.history.attempts").value(1))
                .andExpect(jsonPath("$.history.nextReviewAt").doesNotExist());
        submit("python-basics", answers("python-basics", 4)).andExpect(status().isOk())
                .andExpect(jsonPath("$.passed").value(true))
                .andExpect(jsonPath("$.history.attempts").value(2))
                .andExpect(jsonPath("$.history.passedAttempts").value(1))
                .andExpect(jsonPath("$.history.bestScorePercent").value(100))
                .andExpect(jsonPath("$.history.lastScorePercent").value(100))
                .andExpect(jsonPath("$.history.averageScorePercent").value(62))
                .andExpect(jsonPath("$.history.reviewLevel").value(1))
                .andExpect(jsonPath("$.history.nextReviewAt").isNotEmpty())
                .andExpect(jsonPath("$.history.reviewDue").value(false))
                .andExpect(jsonPath("$.history.recent[0].scorePercent").value(100))
                .andExpect(jsonPath("$.history.recent[1].scorePercent").value(25));

        assertThat(attempts.findByUserIdAndCourseIdOrderByAttemptedAtAsc(userId, "python-basics"))
                .extracting(ExamAttempt::passed).containsExactly(false, true);
        mvc.perform(get("/api/courses/python-basics/exam/history").cookie(Sessions.cookie(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attempts").value(2));
        mvc.perform(get("/api/courses/python-basics/exam").cookie(Sessions.cookie(token)))
                .andExpect(jsonPath("$.history.attempts").value(2));
        mvc.perform(get("/api/courses/nope/exam/history").cookie(Sessions.cookie(token)))
                .andExpect(status().isNotFound());
    }

    @Test
    void invalidOrLockedSubmissionsAreNotRecorded() throws Exception {
        submit("ml-fundamentals", unloadedAnswers("ml-fundamentals")).andExpect(status().isForbidden());
        load("python-basics");
        submit("python-basics", Map.of("x", "y")).andExpect(status().isBadRequest());
        assertThat(attempts.findAll()).isEmpty();
    }

    @Test
    void questionsMissedLastTimeComeFirst() throws Exception {
        List<String> first = load("python-basics");
        submit("python-basics", answersFor("python-basics", first, 3)).andExpect(status().isOk()); // 4e ratée
        String missed = first.get(3);
        for (int i = 0; i < 5; i++) {
            mvc.perform(get("/api/courses/python-basics/exam").cookie(Sessions.cookie(token)))
                    .andExpect(jsonPath("$.questions[0].id").value(missed))
                    .andExpect(jsonPath("$.questions", Matchers.hasSize(4)));
        }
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
            submit("python-basics", answersFor("python-basics", drawn, 4)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.total").value(ExamDefinition.QUESTIONS_PER_ATTEMPT));
        }
        assertThat(seen).hasSize(bank);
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
}
