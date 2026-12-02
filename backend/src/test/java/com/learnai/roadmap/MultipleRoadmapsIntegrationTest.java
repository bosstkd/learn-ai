package com.learnai.roadmap;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.learnai.progress.CourseProgressRepository;
import com.learnai.roadmap.RoadmapDefinition.CourseDefinition;
import com.learnai.roadmap.RoadmapDefinition.StepDefinition;
import com.learnai.support.Accounts;
import com.learnai.support.InMemoryMongo;
import com.learnai.support.RecordingMailer;
import com.learnai.support.Sessions;
import com.learnai.user.UserRepository;
import java.util.List;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/** Dette « Roadmap unique » : plusieurs roadmaps coexistent et sont choisies par le paramètre roadmapId. */
@SpringBootTest
@AutoConfigureMockMvc
class MultipleRoadmapsIntegrationTest {

    private static final String OTHER = "data-engineer";

    @DynamicPropertySource
    static void mongoProperties(DynamicPropertyRegistry registry) {
        InMemoryMongo.register(registry);
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private RecordingMailer mailer;

    @Autowired
    private UserRepository users;

    @Autowired
    private CourseProgressRepository progress;

    @Autowired
    private RoadmapSeeder seeder;

    @Autowired
    private RoadmapRepository roadmaps;

    @Autowired
    private StepRepository steps;

    @Autowired
    private CourseRepository courses;

    private String token;

    @BeforeEach
    void setUp() throws Exception {
        users.deleteAll();
        progress.deleteAll();
        seeder.load(new RoadmapDefinition(OTHER, "Data Engineer Roadmap", "Pipelines and warehouses.", List.of(
                new StepDefinition("de-sql", "SQL", "Query data.", List.of(
                        new CourseDefinition("de-sql-basics", "SQL Basics", "SELECT and JOIN."))),
                new StepDefinition("de-pipelines", "Pipelines", "Move data.", List.of(
                        new CourseDefinition("de-airflow", "Airflow", "Orchestration."))))));
        token = Sessions.token(Accounts.register(mvc, mailer, "ada@example.com", "secret123456"));
    }

    @AfterEach
    void removeOtherRoadmap() {
        courses.deleteByRoadmapIdAndIdNotIn(OTHER, List.of());
        steps.deleteByRoadmapIdAndIdNotIn(OTHER, List.of());
        roadmaps.deleteById(OTHER);
    }

    @Test
    void withoutParameterTheDefaultRoadmapIsServed() throws Exception {
        mvc.perform(get("/api/roadmap").cookie(Sessions.cookie(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(RoadmapService.DEFAULT_ROADMAP_ID));
    }

    @Test
    void theRoadmapIdParameterSelectsAnotherRoadmap() throws Exception {
        mvc.perform(get("/api/roadmap").param("roadmapId", OTHER).cookie(Sessions.cookie(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(OTHER))
                .andExpect(jsonPath("$.title").value("Data Engineer Roadmap"))
                .andExpect(jsonPath("$.steps[*].id").value(Matchers.contains("de-sql", "de-pipelines")))
                .andExpect(jsonPath("$.steps[0].status").value("AVAILABLE"))
                .andExpect(jsonPath("$.steps[1].status").value("LOCKED"))
                .andExpect(jsonPath("$.progress.totalCourses").value(2));
    }

    @Test
    void anUnknownRoadmapIsNotFound() throws Exception {
        mvc.perform(get("/api/roadmap").param("roadmapId", "nope").cookie(Sessions.cookie(token)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Roadmap not found."));
    }

    @Test
    void availableRoadmapsAreListed() throws Exception {
        mvc.perform(get("/api/roadmaps").cookie(Sessions.cookie(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id").value(Matchers.contains("ai-engineer", OTHER)))
                .andExpect(jsonPath("$[0].defaultRoadmap").value(true))
                .andExpect(jsonPath("$[1].defaultRoadmap").value(false))
                .andExpect(jsonPath("$[1].title").value("Data Engineer Roadmap"));
        mvc.perform(get("/api/roadmaps")).andExpect(status().isUnauthorized());
    }

    @Test
    void coursesAreCheckedAgainstTheirOwnRoadmap() throws Exception {
        mvc.perform(get("/api/courses/de-sql-basics").cookie(Sessions.cookie(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stepId").value("de-sql"));
        mvc.perform(get("/api/courses/de-airflow").cookie(Sessions.cookie(token)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.missingPrerequisites[?(@.courseId == 'de-sql-basics')].courseTitle").value("SQL Basics"));

        mvc.perform(post("/api/courses/de-sql-basics/start").cookie(Sessions.cookie(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.started").value(true));
        mvc.perform(get("/api/roadmap").param("roadmapId", OTHER).cookie(Sessions.cookie(token)))
                .andExpect(jsonPath("$.steps[0].status").value("IN_PROGRESS"));
        mvc.perform(get("/api/roadmap").cookie(Sessions.cookie(token)))
                .andExpect(jsonPath("$.steps[0].status").value("AVAILABLE"));
    }

    /** Dette « Roadmap retirée non supprimée » : au démarrage, une roadmap sans fichier est supprimée. */
    @Test
    void aRoadmapWhoseFileDisappearedIsRemovedAtStartupButLearnerProgressIsKept() throws Exception {
        mvc.perform(post("/api/courses/de-sql-basics/start").cookie(Sessions.cookie(token)))
                .andExpect(status().isOk());

        seeder.run(null); // démarrage : seuls les fichiers de src/main/resources/roadmap existent

        org.assertj.core.api.Assertions.assertThat(roadmaps.existsById(OTHER)).isFalse();
        org.assertj.core.api.Assertions.assertThat(steps.findAll()).noneMatch(s -> OTHER.equals(s.getRoadmapId()));
        org.assertj.core.api.Assertions.assertThat(courses.findAll()).noneMatch(c -> OTHER.equals(c.getRoadmapId()));
        org.assertj.core.api.Assertions.assertThat(progress.findAll()).anyMatch(p -> "de-sql-basics".equals(p.getCourseId()));
        mvc.perform(get("/api/roadmap").param("roadmapId", OTHER).cookie(Sessions.cookie(token)))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/courses/de-sql-basics").cookie(Sessions.cookie(token)))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/roadmaps").cookie(Sessions.cookie(token)))
                .andExpect(jsonPath("$[*].id").value(Matchers.contains("ai-engineer")));
        mvc.perform(get("/api/roadmap").cookie(Sessions.cookie(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(RoadmapService.DEFAULT_ROADMAP_ID));
    }

    @Test
    void theDefaultRoadmapIsNeverPruned() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> seeder.pruneRemoved(java.util.Set.of(OTHER)))
                .hasMessageContaining("default roadmap");
        org.assertj.core.api.Assertions.assertThat(roadmaps.existsById(RoadmapService.DEFAULT_ROADMAP_ID)).isTrue();
        org.assertj.core.api.Assertions.assertThat(roadmaps.existsById(OTHER)).isTrue();
    }
}
