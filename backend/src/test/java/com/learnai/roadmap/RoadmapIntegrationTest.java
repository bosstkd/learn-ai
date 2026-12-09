package com.learnai.roadmap;

import com.learnai.support.Accounts;
import com.learnai.support.RecordingMailer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.auth.RegisterRequest;
import com.learnai.progress.CourseProgress;
import com.learnai.progress.CourseProgressRepository;
import com.learnai.roadmap.RoadmapDefinition.CourseDefinition;
import com.learnai.roadmap.RoadmapDefinition.StepDefinition;
import com.learnai.support.InMemoryMongo;
import com.learnai.support.Sessions;
import com.learnai.user.UserRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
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

@SpringBootTest
@AutoConfigureMockMvc
class RoadmapIntegrationTest {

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
    private CourseRepository courseRepository;

    @Autowired
    private StepRepository stepRepository;

    @Autowired
    private RoadmapSeeder seeder;

    @Autowired
    private com.learnai.i18n.ContentTranslations translations;

    @BeforeEach
    void setUp() {
        userRepository.deleteAll();
        progressRepository.deleteAll();
        // Story #129 : les roadmaps SYNTHÉTIQUES de ces tests (id ai-engineer, autres modules) divergent de la
        // variante française livrée (refusée par le contrôle de cohérence) : chargées sans traduction.
        seeder.setTranslations(com.learnai.i18n.ContentTranslations.none());
    }

    @AfterEach
    void restoreDefaultRoadmap() throws Exception {
        seeder.setTranslations(translations);
        seeder.load(seeder.readDefault());
    }

    /** Inscrit un apprenant et renvoie {id, token}. */
    private String[] registerLearner(String email) throws Exception {
        MvcResult registered = Accounts.register(mvc, mailer, email, "secret123456");
        String body = registered.getResponse().getContentAsString();
        JsonNode json = objectMapper.readTree(body);
        return new String[] {json.at("/user/id").asText(), Sessions.token(registered)};
    }

    private ResultActions getRoadmap(String token) throws Exception {
        return mvc.perform(get("/api/roadmap").cookie(Sessions.cookie(token)));
    }

    private void progress(String userId, ProgressStatus status, String... courseIds) {
        for (String id : courseIds) {
            progressRepository.save(new CourseProgress(userId, id, status, Instant.now()));
        }
    }

    @Test
    void requiresAuthentication() throws Exception {
        mvc.perform(get("/api/roadmap"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Authentication required."));
    }

    @Test
    void seededRoadmapListsAllStepsInOrderWithTheirCourses() throws Exception {
        String[] learner = registerLearner("ada@example.com");
        getRoadmap(learner[1])
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("ai-engineer"))
                .andExpect(jsonPath("$.title").value("AI Engineer Roadmap"))
                .andExpect(jsonPath("$.steps[*].id").value(org.hamcrest.Matchers.contains(
                        "python", "mathematics", "machine-learning", "deep-learning", "llm", "mlops")))
                .andExpect(jsonPath("$.steps[*].order").value(org.hamcrest.Matchers.contains(1, 2, 3, 4, 5, 6)))
                .andExpect(jsonPath("$.steps[0].title").value("Python"))
                .andExpect(jsonPath("$.steps[0].description").isNotEmpty())
                .andExpect(jsonPath("$.steps[0].courses[0].id").value("python-basics"))
                .andExpect(jsonPath("$.steps[0].courses[0].title").value("Python Basics"))
                .andExpect(jsonPath("$.steps[0].courses[*].order").value(org.hamcrest.Matchers.contains(1, 2, 3, 4)))
                .andExpect(jsonPath("$.steps[*].courses.length()").value(everyItem(org.hamcrest.Matchers.greaterThan(0))))
                .andExpect(jsonPath("$.steps[0].status").value("AVAILABLE"))
                .andExpect(jsonPath("$.steps[1].status").value("LOCKED"))
                .andExpect(jsonPath("$.steps[5].status").value("LOCKED"))
                .andExpect(jsonPath("$.progress.validatedCourses").value(0))
                .andExpect(jsonPath("$.progress.totalCourses").value(25))
                .andExpect(jsonPath("$.progress.percent").value(0));
    }

    @Test
    void statusesAndPercentReflectTheLearnersOwnProgress() throws Exception {
        String[] ada = registerLearner("ada@example.com");
        String[] bob = registerLearner("bob@example.com");

        progress(ada[0], ProgressStatus.VALIDATED, "python-basics");
        getRoadmap(ada[1])
                .andExpect(jsonPath("$.steps[0].status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.steps[0].courses[0].status").value("VALIDATED"))
                .andExpect(jsonPath("$.steps[0].courses[1].status").value("AVAILABLE"))
                .andExpect(jsonPath("$.progress.validatedCourses").value(1))
                .andExpect(jsonPath("$.progress.percent").value(4));

        // Chaque cours validé met à jour le pourcentage ; l'étape suivante se déverrouille.
        progress(ada[0], ProgressStatus.VALIDATED, "python-data-structures", "python-oop-and-modules",
                "python-numpy-pandas");
        progress(ada[0], ProgressStatus.STARTED, "math-linear-algebra");
        getRoadmap(ada[1])
                .andExpect(jsonPath("$.steps[0].status").value("VALIDATED"))
                .andExpect(jsonPath("$.steps[0].progress.percent").value(100))
                .andExpect(jsonPath("$.steps[1].status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.steps[1].courses[0].status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.steps[2].status").value("LOCKED"))
                .andExpect(jsonPath("$.steps[2].courses[*].status").value(everyItem(is("LOCKED"))))
                .andExpect(jsonPath("$.progress.validatedCourses").value(4))
                .andExpect(jsonPath("$.progress.percent").value(16));

        // La progression d'un apprenant n'est pas visible par un autre.
        getRoadmap(bob[1])
                .andExpect(jsonPath("$.steps[0].status").value("AVAILABLE"))
                .andExpect(jsonPath("$.progress.validatedCourses").value(0));
    }

    @Test
    void loadsUnderTwoSecondsWith100Courses() throws Exception {
        List<StepDefinition> steps = new ArrayList<>();
        for (int s = 1; s <= 6; s++) {
            int step = s;
            int count = s <= 4 ? 17 : 16; // 17 * 4 + 16 * 2 = 100 cours
            steps.add(new StepDefinition("perf-step-" + s, "Step " + s, "Description " + s,
                    IntStream.rangeClosed(1, count)
                            .mapToObj(c -> new CourseDefinition("perf-" + step + "-" + c, "Course " + step + "." + c,
                                    "Summary"))
                            .toList()));
        }
        seeder.load(new RoadmapDefinition(RoadmapService.DEFAULT_ROADMAP_ID, "Perf roadmap", "desc", steps));
        String[] ada = registerLearner("ada@example.com");
        progress(ada[0], ProgressStatus.VALIDATED, "perf-1-1", "perf-1-2");
        getRoadmap(ada[1]).andExpect(status().isOk()); // préchauffage

        long start = System.nanoTime();
        getRoadmap(ada[1])
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.progress.totalCourses").value(100))
                .andExpect(jsonPath("$.progress.percent").value(2))
                .andExpect(jsonPath("$.steps.length()").value(6))
                .andExpect(jsonPath("$.steps[0].courses[0].status").value("VALIDATED"))
                .andExpect(jsonPath("$.steps[0].courses[2].status").value("AVAILABLE"))
                .andExpect(jsonPath("$.steps[0].courses[2].durationMinutes").value(0)) // pas de contenu
                .andExpect(jsonPath("$.steps[5].courses[15].status").value("LOCKED"));
        long elapsedMs = (System.nanoTime() - start) / 1_000_000;
        assertThat(elapsedMs).isLessThan(2000);
    }

    @Test
    void seederIsIdempotentAndRemovesObsoleteContent() throws Exception {
        RoadmapDefinition base = seeder.readDefault();
        seeder.load(base);
        seeder.load(base);
        assertThat(stepRepository.findByRoadmapIdOrderByOrderAsc("ai-engineer")).hasSize(6);
        assertThat(courseRepository.findByRoadmapIdOrderByOrderAsc("ai-engineer")).hasSize(25);

        List<StepDefinition> reduced = base.steps().subList(0, 2);
        seeder.load(new RoadmapDefinition(base.id(), base.title(), base.description(), reduced));
        assertThat(stepRepository.findByRoadmapIdOrderByOrderAsc("ai-engineer"))
                .extracting(Step::getId).containsExactly("python", "mathematics");
        assertThat(courseRepository.findByRoadmapIdOrderByOrderAsc("ai-engineer")).hasSize(8);
    }
}
