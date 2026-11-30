package com.learnai.placement;

import static com.learnai.placement.PlacementAnswers.answers;
import static com.learnai.placement.PlacementAnswers.p;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.lessThanOrEqualTo;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.auth.RegisterRequest;
import com.learnai.progress.CourseProgress;
import com.learnai.progress.CourseProgressRepository;
import com.learnai.progress.ProgressSource;
import com.learnai.progress.ProgressStatus;
import com.learnai.support.InMemoryMongo;
import com.learnai.support.Sessions;
import com.learnai.user.UserRepository;
import java.time.Instant;
import java.util.Map;
import java.util.stream.Collectors;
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

@SpringBootTest
@AutoConfigureMockMvc
class PlacementIntegrationTest {

    @DynamicPropertySource
    static void mongoProperties(DynamicPropertyRegistry registry) {
        InMemoryMongo.register(registry);
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private CourseProgressRepository progressRepository;

    @Autowired
    private PlacementResultRepository resultRepository;

    private String userId;
    private String token;

    @BeforeEach
    void setUp() throws Exception {
        userRepository.deleteAll();
        progressRepository.deleteAll();
        resultRepository.deleteAll();
        MvcResult registered = mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RegisterRequest("ada@example.com", "secret123456"))))
                .andExpect(status().isCreated())
                .andReturn();
        String body = registered.getResponse().getContentAsString();
        JsonNode json = objectMapper.readTree(body);
        userId = json.at("/user/id").asText();
        token = Sessions.token(registered);
    }

    private ResultActions submit(Map<String, String> answers) throws Exception {
        return mvc.perform(post("/api/placement").cookie(Sessions.cookie(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("answers", answers))));
    }

    private ResultActions authGet(String path) throws Exception {
        return mvc.perform(get(path).cookie(Sessions.cookie(token)));
    }

    private Map<String, CourseProgress> progressByCourse() {
        return progressRepository.findByUserId(userId).stream()
                .collect(Collectors.toMap(CourseProgress::getCourseId, c -> c));
    }

    @Test
    void endpointsRequireAuthentication() throws Exception {
        mvc.perform(get("/api/placement/questionnaire")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/placement")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/placement").contentType(MediaType.APPLICATION_JSON).content("{\"answers\":{}}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void questionnaireListsAtMost15QuestionsWithoutTheAnswers() throws Exception {
        authGet("/api/placement/questionnaire")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalQuestions").value(lessThanOrEqualTo(15)))
                .andExpect(jsonPath("$.estimatedMinutes").value(lessThanOrEqualTo(5)))
                .andExpect(jsonPath("$.questions", hasSize(13)))
                .andExpect(jsonPath("$.questions[0].kind").value("GOAL"))
                .andExpect(jsonPath("$.questions[*].domain").value(hasItem("programming")))
                .andExpect(jsonPath("$.questions[*].domain").value(hasItem("math")))
                .andExpect(jsonPath("$.questions[*].domain").value(hasItem("ml")))
                .andExpect(jsonPath("$.questions[1].options[0].id").value("none"))
                .andExpect(content().string(not(org.hamcrest.Matchers.containsString("correct"))));
    }

    @Test
    void noResultBeforeTheFirstQuestionnaire() throws Exception {
        authGet("/api/placement")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("No placement result yet."));
        authGet("/api/roadmap").andExpect(jsonPath("$.placement").doesNotExist());
    }

    @Test
    void assignsAStartingLevelAndValidatesMasteredCoursesByPlacement() throws Exception {
        submit(answers("llm-apps", p(3, 3), p(1, 2), p(0, 0)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.level.id").value("PROGRAMMER"))
                .andExpect(jsonPath("$.level.title").value("Python programmer"))
                .andExpect(jsonPath("$.level.description").isNotEmpty())
                .andExpect(jsonPath("$.goal.id").value("llm-apps"))
                .andExpect(jsonPath("$.goal.focus").isNotEmpty())
                .andExpect(jsonPath("$.domains[*].mastery").value(contains("MASTERED", "PARTIAL", "NONE")))
                .andExpect(jsonPath("$.placementValidatedCourses[*].id").value(contains(
                        "python-basics", "python-data-structures", "python-oop-and-modules", "python-numpy-pandas",
                        "math-linear-algebra")))
                .andExpect(jsonPath("$.placementValidatedCourses[0].title").value("Python Basics"))
                .andExpect(jsonPath("$.startingPoint.stepId").value("mathematics"))
                .andExpect(jsonPath("$.startingPoint.courseId").value("math-calculus"))
                .andExpect(jsonPath("$.completedAt").isNotEmpty());

        authGet("/api/roadmap")
                .andExpect(jsonPath("$.placement.levelId").value("PROGRAMMER"))
                .andExpect(jsonPath("$.placement.levelTitle").value("Python programmer"))
                .andExpect(jsonPath("$.steps[0].status").value("VALIDATED"))
                .andExpect(jsonPath("$.steps[0].courses[*].validatedByPlacement").value(everyItem(org.hamcrest.Matchers.is(true))))
                .andExpect(jsonPath("$.steps[1].status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.steps[1].courses[0].status").value("VALIDATED"))
                .andExpect(jsonPath("$.steps[1].courses[0].validatedByPlacement").value(true))
                .andExpect(jsonPath("$.steps[1].courses[1].validatedByPlacement").value(false))
                .andExpect(jsonPath("$.progress.validatedCourses").value(5));

        // Les cours validés par positionnement restent accessibles.
        authGet("/api/courses/python-basics").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("VALIDATED"));
        authGet("/api/placement").andExpect(status().isOk()).andExpect(jsonPath("$.level.id").value("PROGRAMMER"));
    }

    @Test
    void retakingReplacesPreviousPlacementButKeepsExamProgress() throws Exception {
        // Validé par examen avant le positionnement / commencé avant le positionnement.
        progressRepository.save(new CourseProgress(userId, "python-basics", ProgressStatus.VALIDATED, Instant.now()));
        progressRepository.save(new CourseProgress(userId, "python-oop-and-modules", ProgressStatus.STARTED, Instant.now()));

        submit(answers("ml-engineer", p(3, 3), p(3, 3), p(0, 0)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.level.id").value("QUANTITATIVE"))
                .andExpect(jsonPath("$.placementValidatedCourses[*].id").value(not(hasItem("python-basics"))))
                .andExpect(jsonPath("$.startingPoint.courseId").value("ml-fundamentals"));
        Map<String, CourseProgress> after = progressByCourse();
        assertThat(after).hasSize(8);
        assertThat(after.get("python-basics").getSource()).isEqualTo(ProgressSource.LEARNING);
        assertThat(after.get("python-oop-and-modules").isValidatedByPlacement()).isTrue();

        // Refait depuis le profil avec un niveau plus bas : les validations par positionnement sont annulées.
        submit(answers("ml-engineer", p(0, 0), p(0, 0), p(0, 0)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.level.id").value("BEGINNER"))
                .andExpect(jsonPath("$.placementValidatedCourses").isEmpty())
                .andExpect(jsonPath("$.startingPoint.courseId").value("python-data-structures"));
        Map<String, CourseProgress> retaken = progressByCourse();
        assertThat(retaken).containsOnlyKeys("python-basics", "python-oop-and-modules");
        assertThat(retaken.get("python-basics").getStatus()).isEqualTo(ProgressStatus.VALIDATED);
        assertThat(retaken.get("python-oop-and-modules").getStatus()).isEqualTo(ProgressStatus.STARTED);
        assertThat(resultRepository.count()).isEqualTo(1);
        authGet("/api/placement").andExpect(jsonPath("$.level.id").value("BEGINNER"));
        authGet("/api/roadmap").andExpect(jsonPath("$.steps[1].status").value("LOCKED"));
    }

    @Test
    void invalidAnswersAreRejectedWithoutChangingAnything() throws Exception {
        Map<String, String> incomplete = new java.util.HashMap<>(answers("llm-apps", p(3, 3), p(3, 3), p(3, 3)));
        incomplete.remove("ml-clustering");
        submit(incomplete)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid placement answers."))
                .andExpect(jsonPath("$.errors.ml-clustering").value("Please answer this question."));
        mvc.perform(post("/api/placement").cookie(Sessions.cookie(token))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.answers").value("Answers are required."));
        assertThat(progressRepository.findByUserId(userId)).isEmpty();
        assertThat(resultRepository.count()).isZero();
    }
}
