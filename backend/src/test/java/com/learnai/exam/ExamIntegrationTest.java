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
import com.learnai.progress.ProgressStatus;
import com.learnai.roadmap.CourseRepository;
import com.learnai.support.Accounts;
import com.learnai.support.InMemoryMongo;
import com.learnai.support.RecordingMailer;
import com.learnai.support.Sessions;
import com.learnai.user.UserRepository;
import java.util.HashMap;
import java.util.Map;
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

    private String userId;
    private String token;

    @BeforeEach
    void setUp() throws Exception {
        users.deleteAll();
        progress.deleteAll();
        MvcResult registered = Accounts.register(mvc, mailer, "ada@example.com", "secret123456");
        userId = json.readTree(registered.getResponse().getContentAsString()).at("/user/id").asText();
        token = Sessions.token(registered);
    }

    private ResultActions submit(String courseId, Map<String, String> answers) throws Exception {
        return mvc.perform(post("/api/courses/" + courseId + "/exam").cookie(Sessions.cookie(token))
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("answers", answers))));
    }

    /** Réponses : les {@code correct} premières questions justes, les autres fausses. */
    private Map<String, String> answers(String courseId, int correct) {
        Map<String, String> answers = new HashMap<>();
        int i = 0;
        for (ExamDefinition.Question q : catalog.find(courseId).orElseThrow().questions()) {
            String wrong = q.options().stream().map(ExamDefinition.Option::id)
                    .filter(id -> !id.equals(q.correctOptionId())).findFirst().orElseThrow();
            answers.put(q.id(), i++ < correct ? q.correctOptionId() : wrong);
        }
        return answers;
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
                .andExpect(jsonPath("$.questions", Matchers.hasSize(4)))
                .andExpect(jsonPath("$.questions[0].options[0].label").isNotEmpty())
                .andExpect(jsonPath("$.questions[0].correctOptionId").doesNotExist())
                .andExpect(jsonPath("$.questions[0].explanation").doesNotExist());
    }

    @Test
    void lockedUnknownOrAnonymousAccessIsRejected() throws Exception {
        mvc.perform(get("/api/courses/ml-fundamentals/exam").cookie(Sessions.cookie(token)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.missingPrerequisites").isNotEmpty());
        submit("ml-fundamentals", answers("ml-fundamentals", 4)).andExpect(status().isForbidden());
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
}
