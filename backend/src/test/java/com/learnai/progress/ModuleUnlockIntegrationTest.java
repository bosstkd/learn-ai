package com.learnai.progress;

import com.learnai.roadmap.ProgressStatus;

import com.learnai.support.Accounts;
import com.learnai.support.RecordingMailer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.auth.RegisterRequest;
import com.learnai.course.CourseLockedException;
import com.learnai.course.CourseNotFoundException;
import com.learnai.progress.CourseValidation.UnlockedStep;
import com.learnai.roadmap.RoadmapDefinition;
import com.learnai.roadmap.RoadmapDefinition.StepDefinition;
import com.learnai.roadmap.RoadmapSeeder;
import com.learnai.support.InMemoryMongo;
import com.learnai.support.Sessions;
import com.learnai.user.UserRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.AfterEach;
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

/** Déblocage progressif des modules sur la roadmap réelle (graphe de prérequis de ai-engineer.json). */
@SpringBootTest
@AutoConfigureMockMvc
class ModuleUnlockIntegrationTest {

    private static final String[] PYTHON = {"python-basics", "python-data-structures", "python-oop-and-modules",
            "python-numpy-pandas"};
    private static final String[] MATHS = {"math-linear-algebra", "math-calculus", "math-probability",
            "math-statistics"};
    private static final String[] ML = {"ml-fundamentals", "ml-regression-classification", "ml-model-evaluation",
            "ml-unsupervised"};

    @DynamicPropertySource
    static void mongoProperties(DynamicPropertyRegistry registry) {
        InMemoryMongo.register(registry);
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private RecordingMailer mailer;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private CourseProgressRepository progressRepository;

    @Autowired
    private ProgressService progressService;

    @Autowired
    private RoadmapSeeder seeder;

    @BeforeEach
    void setUp() {
        userRepository.deleteAll();
        progressRepository.deleteAll();
    }

    @AfterEach
    void restoreDefaultRoadmap() throws Exception {
        seeder.load(seeder.readDefault());
    }

    private String[] registerLearner(String email) throws Exception {
        MvcResult registered = Accounts.register(mvc, mailer, email, "secret123456");
        String body = registered.getResponse().getContentAsString();
        JsonNode json = objectMapper.readTree(body);
        return new String[] {json.at("/user/id").asText(), Sessions.token(registered)};
    }

    private ResultActions getCourse(String token, String courseId) throws Exception {
        return mvc.perform(get("/api/courses/" + courseId).cookie(Sessions.cookie(token)));
    }

    private ResultActions getRoadmap(String token) throws Exception {
        return mvc.perform(get("/api/roadmap").cookie(Sessions.cookie(token)));
    }

    private CourseValidation passAll(String userId, String... courseIds) {
        CourseValidation last = null;
        for (String id : courseIds) {
            last = progressService.validateByExam(userId, id);
        }
        return last;
    }

    @Test
    void roadmapExposesTheDirectPrerequisiteModulesOfEachStep() throws Exception {
        String[] ada = registerLearner("ada@example.com");
        getRoadmap(ada[1])
                .andExpect(jsonPath("$.steps[0].prerequisites").isEmpty())
                .andExpect(jsonPath("$.steps[2].id").value("machine-learning"))
                .andExpect(jsonPath("$.steps[2].prerequisites[*].stepId").value(
                        Matchers.contains("python", "mathematics")))
                .andExpect(jsonPath("$.steps[2].prerequisites[0].title").value("Python"))
                .andExpect(jsonPath("$.steps[2].prerequisites[0].validated").value(false))
                .andExpect(jsonPath("$.steps[3].prerequisites[*].stepId").value(
                        Matchers.contains("machine-learning", "mathematics")))
                .andExpect(jsonPath("$.steps[5].prerequisites[*].stepId").value(
                        Matchers.contains("machine-learning")));
    }

    @Test
    void passingTheLastExamOfAModuleUnlocksItsDependentsImmediately() throws Exception {
        String[] ada = registerLearner("ada@example.com");
        getCourse(ada[1], "math-linear-algebra").andExpect(status().isForbidden());

        CourseValidation partial = passAll(ada[0], "python-basics", "python-data-structures",
                "python-oop-and-modules");
        assertThat(partial.stepValidated()).isFalse();
        assertThat(partial.unlockedSteps()).isEmpty();

        CourseValidation last = progressService.validateByExam(ada[0], "python-numpy-pandas");
        assertThat(last).isEqualTo(new CourseValidation("python-numpy-pandas", "python", true,
                List.of(new UnlockedStep("mathematics", "Mathematics"))));
        // Aucune autre action : le cours suivant est accessible dès la requête suivante.
        getCourse(ada[1], "math-linear-algebra").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("AVAILABLE"));
        // Machine Learning requiert aussi Mathematics.
        getCourse(ada[1], "ml-fundamentals").andExpect(status().isForbidden())
                .andExpect(jsonPath("$.missingPrerequisites.length()").value(4))
                .andExpect(jsonPath("$.missingPrerequisites[?(@.courseId == 'math-statistics')].courseTitle").value("Statistics"));

        assertThat(passAll(ada[0], MATHS).unlockedSteps()).extracting(UnlockedStep::id)
                .containsExactly("machine-learning");
        // Un module requis par deux modules les débloque tous les deux.
        assertThat(passAll(ada[0], ML).unlockedSteps()).extracting(UnlockedStep::id)
                .containsExactly("deep-learning", "mlops");
        getCourse(ada[1], "dl-neural-networks").andExpect(status().isOk());
        getCourse(ada[1], "mlops-model-serving").andExpect(status().isOk());
        getCourse(ada[1], "llm-how-llms-work").andExpect(status().isForbidden());
        getRoadmap(ada[1])
                .andExpect(jsonPath("$.steps[*].status").value(Matchers.contains(
                        "VALIDATED", "VALIDATED", "VALIDATED", "AVAILABLE", "LOCKED", "AVAILABLE")))
                .andExpect(jsonPath("$.progress.validatedCourses").value(12));
    }

    @Test
    void moduleWithTwoPrerequisitesNeedsBoth() throws Exception {
        String[] ada = registerLearner("ada@example.com");
        // Progression antérieure : Mathematics validé sans Python (ex. positionnement partiel).
        for (String id : MATHS) {
            progressRepository.save(new CourseProgress(ada[0], id, ProgressStatus.VALIDATED, Instant.now()));
        }
        getCourse(ada[1], "ml-fundamentals").andExpect(status().isForbidden())
                .andExpect(jsonPath("$.missingPrerequisites.length()").value(4))
                .andExpect(jsonPath("$.missingPrerequisites[?(@.courseId == 'python-basics')].courseTitle").value("Python Basics"));

        assertThat(passAll(ada[0], PYTHON).unlockedSteps()).extracting(UnlockedStep::id)
                .containsExactly("machine-learning");
        getCourse(ada[1], "ml-fundamentals").andExpect(status().isOk());
    }

    @Test
    void examOfALockedOrUnknownCourseCannotBeValidated() throws Exception {
        String[] ada = registerLearner("ada@example.com");
        assertThatThrownBy(() -> progressService.validateByExam(ada[0], "ml-fundamentals"))
                .isInstanceOf(CourseLockedException.class)
                .satisfies(e -> assertThat(((CourseLockedException) e).getMissingPrerequisites()).hasSize(8));
        assertThatThrownBy(() -> progressService.validateByExam(ada[0], "nope"))
                .isInstanceOf(CourseNotFoundException.class);
        assertThat(progressRepository.findByUserId(ada[0])).isEmpty();
    }

    @Test
    void examValidationOverridesAPlacementValidationAndIsIdempotent() throws Exception {
        String[] ada = registerLearner("ada@example.com");
        progressRepository.save(new CourseProgress(ada[0], "python-basics", ProgressStatus.VALIDATED, Instant.now(),
                ProgressSource.PLACEMENT));
        progressService.validateByExam(ada[0], "python-basics");
        progressService.validateByExam(ada[0], "python-basics");
        List<CourseProgress> saved = progressRepository.findByUserId(ada[0]);
        assertThat(saved).hasSize(1);
        assertThat(saved.get(0).getStatus()).isEqualTo(ProgressStatus.VALIDATED);
        assertThat(saved.get(0).getSource()).isEqualTo(ProgressSource.LEARNING);
    }

    @Test
    void seederRejectsAnInvalidPrerequisiteGraphWithoutWritingAnything() throws Exception {
        RoadmapDefinition base = seeder.readDefault();
        List<StepDefinition> steps = new ArrayList<>(base.steps());
        StepDefinition first = steps.get(0);
        steps.set(0, new StepDefinition(first.id(), "Renamed", first.description(), List.of("mlops"),
                first.courses()));
        assertThatThrownBy(() -> seeder.load(new RoadmapDefinition(base.id(), base.title(), base.description(), steps)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("mlops");
        String[] ada = registerLearner("ada@example.com");
        getRoadmap(ada[1]).andExpect(jsonPath("$.steps[0].title").value("Python"));
    }
}
