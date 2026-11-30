package com.learnai.course;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.auth.RegisterRequest;
import com.learnai.progress.CourseProgress;
import com.learnai.progress.CourseProgressRepository;
import com.learnai.progress.ProgressStatus;
import com.learnai.support.InMemoryMongo;
import com.learnai.support.Sessions;
import com.learnai.user.UserRepository;
import java.time.Instant;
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

@SpringBootTest
@AutoConfigureMockMvc
class CourseAccessIntegrationTest {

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

    @BeforeEach
    void setUp() {
        userRepository.deleteAll();
        progressRepository.deleteAll();
    }

    private String[] registerLearner(String email) throws Exception {
        MvcResult registered = mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RegisterRequest(email, "secret123456"))))
                .andExpect(status().isCreated())
                .andReturn();
        String body = registered.getResponse().getContentAsString();
        JsonNode json = objectMapper.readTree(body);
        return new String[] {json.at("/user/id").asText(), Sessions.token(registered)};
    }

    private ResultActions getCourse(String token, String courseId) throws Exception {
        return mvc.perform(get("/api/courses/" + courseId).cookie(Sessions.cookie(token)));
    }

    private void validate(String userId, String... courseIds) {
        for (String id : courseIds) {
            progressRepository.save(new CourseProgress(userId, id, ProgressStatus.VALIDATED, Instant.now()));
        }
    }

    @Test
    void requiresAuthentication() throws Exception {
        mvc.perform(get("/api/courses/python-basics")).andExpect(status().isUnauthorized());
    }

    @Test
    void coursesOfTheFirstStepAreAccessible() throws Exception {
        String[] ada = registerLearner("ada@example.com");
        getCourse(ada[1], "python-basics")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("python-basics"))
                .andExpect(jsonPath("$.stepId").value("python"))
                .andExpect(jsonPath("$.title").value("Python Basics"))
                .andExpect(jsonPath("$.status").value("AVAILABLE"));
    }

    @Test
    void lockedCourseIsRefusedWith403AndTheMissingPrerequisites() throws Exception {
        String[] ada = registerLearner("ada@example.com");
        validate(ada[0], "python-basics", "python-data-structures");
        getCourse(ada[1], "math-linear-algebra")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("This course is locked. Validate its prerequisite modules first."))
                .andExpect(jsonPath("$.errors.length()").value(2))
                .andExpect(jsonPath("$.errors.python-oop-and-modules").value("Modules, Packages and OOP"))
                .andExpect(jsonPath("$.errors.python-numpy-pandas").value("NumPy and pandas"));
    }

    @Test
    void validatingEveryCourseOfAStepUnlocksTheNextOne() throws Exception {
        String[] ada = registerLearner("ada@example.com");
        String[] bob = registerLearner("bob@example.com");
        validate(ada[0], "python-basics", "python-data-structures", "python-oop-and-modules");
        getCourse(ada[1], "math-calculus").andExpect(status().isForbidden());

        validate(ada[0], "python-numpy-pandas");
        getCourse(ada[1], "math-calculus")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("AVAILABLE"));
        // La step d'après reste verrouillée, et la progression d'Ada ne débloque rien pour Bob.
        getCourse(ada[1], "ml-fundamentals").andExpect(status().isForbidden());
        getCourse(bob[1], "math-calculus").andExpect(status().isForbidden());
    }

    @Test
    void roadmapExposesMissingPrerequisitesOfLockedSteps() throws Exception {
        String[] ada = registerLearner("ada@example.com");
        validate(ada[0], "python-basics", "python-data-structures", "python-oop-and-modules");
        mvc.perform(get("/api/roadmap").cookie(Sessions.cookie(ada[1])))
                .andExpect(jsonPath("$.steps[0].missingPrerequisites").isEmpty())
                .andExpect(jsonPath("$.steps[1].missingPrerequisites[0].courseId").value("python-numpy-pandas"))
                .andExpect(jsonPath("$.steps[1].missingPrerequisites[0].courseTitle").value("NumPy and pandas"))
                .andExpect(jsonPath("$.steps[1].missingPrerequisites[0].stepTitle").value("Python"))
                .andExpect(jsonPath("$.steps[2].missingPrerequisites[*].courseId").value(Matchers.contains(
                        "python-numpy-pandas", "math-linear-algebra", "math-calculus", "math-probability",
                        "math-statistics")));
    }

    @Test
    void unknownCourseIs404() throws Exception {
        String[] ada = registerLearner("ada@example.com");
        getCourse(ada[1], "does-not-exist")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Course not found."));
    }
}
