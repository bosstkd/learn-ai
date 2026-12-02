package com.learnai.progress;

import com.learnai.roadmap.ProgressStatus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.placement.PlacementResult;
import com.learnai.placement.PlacementResultRepository;
import com.learnai.support.Accounts;
import com.learnai.support.InMemoryMongo;
import com.learnai.support.RecordingMailer;
import com.learnai.support.Sessions;
import com.learnai.user.UserRepository;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

/** Dette « Progression non alimentée » : POST /api/courses/{id}/start écrit course_progress (STARTED). */
@SpringBootTest
@AutoConfigureMockMvc
class CourseStartIntegrationTest {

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
    private PlacementResultRepository placements;

    @Autowired
    private ProgressService progressService;

    private String userId;
    private String token;

    @BeforeEach
    void setUp() throws Exception {
        users.deleteAll();
        progress.deleteAll();
        placements.deleteAll();
        MvcResult registered = Accounts.register(mvc, mailer, "ada@example.com", "secret123456");
        userId = json.readTree(registered.getResponse().getContentAsString()).at("/user/id").asText();
        token = Sessions.token(registered);
    }

    private ResultActions start(String courseId) throws Exception {
        return mvc.perform(post("/api/courses/" + courseId + "/start").cookie(Sessions.cookie(token)));
    }

    @Test
    void startingAnAvailableCourseRecordsItAndShowsItInProgress() throws Exception {
        start("python-basics").andExpect(status().isOk())
                .andExpect(jsonPath("$.courseId").value("python-basics"))
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.started").value(true));

        CourseProgress saved = progress.findByUserIdAndCourseId(userId, "python-basics").orElseThrow();
        assertThat(saved.getStatus()).isEqualTo(ProgressStatus.STARTED);
        assertThat(saved.getSource()).isEqualTo(ProgressSource.LEARNING);
        mvc.perform(get("/api/roadmap").cookie(Sessions.cookie(token)))
                .andExpect(jsonPath("$.steps[0].status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.steps[0].courses[0].status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.progress.validatedCourses").value(0));
    }

    @Test
    void startingTwiceIsIdempotent() throws Exception {
        start("python-basics").andExpect(jsonPath("$.started").value(true));
        start("python-basics").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.started").value(false));
        assertThat(progress.findByUserId(userId)).hasSize(1);
    }

    @Test
    void aValidatedCourseIsNeverDowngraded() throws Exception {
        progressService.validateByExam(userId, "python-basics");
        start("python-basics").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("VALIDATED"))
                .andExpect(jsonPath("$.started").value(false));
        assertThat(progress.findByUserIdAndCourseId(userId, "python-basics").orElseThrow().getStatus())
                .isEqualTo(ProgressStatus.VALIDATED);
    }

    @Test
    void aCourseValidatedByPlacementIsNotWritten() throws Exception {
        placements.save(new PlacementResult(userId, "q", null, Map.of(), "goal", "PROGRAMMER", "Programmer", List.of(),
                List.of(new PlacementResult.CourseRef("python-basics", "Python Basics")), null, Instant.now(), null));
        start("python-basics").andExpect(jsonPath("$.status").value("VALIDATED"))
                .andExpect(jsonPath("$.started").value(false));
        assertThat(progress.findByUserId(userId)).isEmpty();
    }

    @Test
    void lockedOrUnknownCoursesAreRejectedWithoutWriting() throws Exception {
        start("ml-fundamentals").andExpect(status().isForbidden());
        start("does-not-exist").andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Course not found."));
        assertThat(progress.findByUserId(userId)).isEmpty();
    }

    @Test
    void requiresASession() throws Exception {
        mvc.perform(post("/api/courses/python-basics/start")).andExpect(status().isUnauthorized());
    }
}
