package com.learnai.placement;

import static com.learnai.placement.PlacementAnswers.answers;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.roadmap.CourseRepository;
import com.learnai.roadmap.RoadmapDefinition;
import com.learnai.roadmap.RoadmapRepository;
import com.learnai.roadmap.RoadmapSeeder;
import com.learnai.roadmap.StepRepository;
import com.learnai.support.Accounts;
import com.learnai.support.InMemoryMongo;
import com.learnai.support.RecordingMailer;
import com.learnai.support.Sessions;
import com.learnai.user.UserRepository;
import jakarta.servlet.http.Cookie;
import java.util.List;
import java.util.Map;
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
import org.springframework.test.web.servlet.ResultActions;

/**
 * Plusieurs roadmaps chargées depuis plusieurs fichiers (motifs élargis aux fichiers de test
 * {@code roadmap-it/} et {@code placement-it/}), chacune avec son positionnement (paramètre {@code roadmapId}).
 */
@SpringBootTest(properties = {
        "app.roadmap.seed-pattern=classpath*:roadmap*/*.json",
        "app.placement.pattern=classpath*:placement*/*.json"})
@AutoConfigureMockMvc
class PlacementPerRoadmapIntegrationTest {

    private static final String DATA = "data-roadmap";
    private static final String BARE = "bare-roadmap";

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
    private RoadmapSeeder seeder;

    @Autowired
    private RoadmapRepository roadmaps;

    @Autowired
    private StepRepository steps;

    @Autowired
    private CourseRepository courses;

    @Autowired
    private PlacementResultRepository results;

    @Autowired
    private PlacementSkipRepository skips;

    @Autowired
    private ObjectMapper objectMapper;

    private Cookie session;

    @BeforeEach
    void setUp() throws Exception {
        users.deleteAll();
        results.deleteAll();
        skips.deleteAll();
        seeder.run(null); // tous les fichiers du motif, comme au démarrage
        // Roadmap sans questionnaire de positionnement.
        seeder.load(new RoadmapDefinition(BARE, "Bare Roadmap", "No placement.", List.of(
                new RoadmapDefinition.StepDefinition("bare-step", "Bare step", "Step.", List.of(
                        new RoadmapDefinition.CourseDefinition("bare-course", "Bare course", "Course."))))));
        session = Sessions.cookie(Sessions.token(Accounts.register(mvc, mailer, "ada@example.com", "secret123456")));
    }

    @AfterEach
    void removeExtraRoadmaps() {
        for (String id : List.of(DATA, BARE)) {
            courses.deleteByRoadmapIdAndIdNotIn(id, List.of());
            steps.deleteByRoadmapIdAndIdNotIn(id, List.of());
            roadmaps.deleteById(id);
        }
        results.deleteAll();
        skips.deleteAll();
    }

    private ResultActions submit(String roadmapId, Map<String, String> answers) throws Exception {
        return mvc.perform(post("/api/placement").param("roadmapId", roadmapId).cookie(session)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("answers", answers))));
    }

    @Test
    void everySeedFileIsLoaded() throws Exception {
        assertThat(seeder.readAll()).extracting(RoadmapDefinition::id).contains("ai-engineer", DATA);
        mvc.perform(get("/api/roadmaps").cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", Matchers.hasItems("ai-engineer", DATA)));
        mvc.perform(get("/api/roadmap").param("roadmapId", DATA).cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.steps[*].id",
                        Matchers.contains("dr-programming", "dr-math", "dr-ml", "dr-dl")));
    }

    @Test
    void eachRoadmapHasItsOwnQuestionnaireOrNone() throws Exception {
        mvc.perform(get("/api/placement/questionnaire").param("roadmapId", DATA).cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("data-roadmap-placement"));
        mvc.perform(get("/api/placement/questionnaire").cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("ai-engineer-placement"));
        mvc.perform(get("/api/placement/questionnaire").param("roadmapId", BARE).cookie(session))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("No placement questionnaire for this roadmap."));
        mvc.perform(post("/api/placement/skip").param("roadmapId", BARE).cookie(session))
                .andExpect(status().isNotFound());

        mvc.perform(get("/api/roadmap").param("roadmapId", BARE).cookie(session))
                .andExpect(jsonPath("$.placementAvailable").value(false));
        mvc.perform(get("/api/roadmap").param("roadmapId", DATA).cookie(session))
                .andExpect(jsonPath("$.placementAvailable").value(true));
        mvc.perform(get("/api/roadmap").cookie(session))
                .andExpect(jsonPath("$.placementAvailable").value(true));
    }

    @Test
    void aPlacementOnlyValidatesTheCoursesOfItsRoadmap() throws Exception {
        submit(DATA, answers("llm-apps", 5, 5, 0, 0))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.level.id").value("QUANTITATIVE"))
                .andExpect(jsonPath("$.placementValidatedCourses[*].id",
                        Matchers.contains("dr-programming-basics", "dr-math-basics")))
                .andExpect(jsonPath("$.startingPoint.courseId").value("dr-ml-basics"));

        mvc.perform(get("/api/roadmap").param("roadmapId", DATA).cookie(session))
                .andExpect(jsonPath("$.placement.levelId").value("QUANTITATIVE"))
                .andExpect(jsonPath("$.progress.validatedCourses").value(2))
                .andExpect(jsonPath("$.steps[0].courses[0].validatedByPlacement").value(true))
                .andExpect(jsonPath("$.steps[2].status").value("AVAILABLE"));
        // La roadmap par défaut n'est pas touchée.
        mvc.perform(get("/api/roadmap").cookie(session))
                .andExpect(jsonPath("$.placement").doesNotExist())
                .andExpect(jsonPath("$.progress.validatedCourses").value(0));
        mvc.perform(get("/api/placement").cookie(session)).andExpect(status().isNotFound());
        mvc.perform(get("/api/placement").param("roadmapId", DATA).cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.level.id").value("QUANTITATIVE"));

        // Un positionnement sur la roadmap par défaut ne remplace pas celui de l'autre roadmap.
        submit("ai-engineer", answers("llm-apps", 5, 0, 0, 0)).andExpect(status().isOk());
        assertThat(results.count()).isEqualTo(2);
        mvc.perform(get("/api/roadmap").param("roadmapId", DATA).cookie(session))
                .andExpect(jsonPath("$.progress.validatedCourses").value(2));
        mvc.perform(get("/api/roadmap").cookie(session))
                .andExpect(jsonPath("$.placement.levelId").value("PROGRAMMER"));
    }

    @Test
    void skippingIsPerRoadmap() throws Exception {
        mvc.perform(post("/api/placement/skip").param("roadmapId", DATA).cookie(session))
                .andExpect(status().isOk());

        mvc.perform(get("/api/roadmap").param("roadmapId", DATA).cookie(session))
                .andExpect(jsonPath("$.placementSkippedAt").isNotEmpty());
        mvc.perform(get("/api/roadmap").cookie(session))
                .andExpect(jsonPath("$.placementSkippedAt").doesNotExist());
    }

    /** Profil : les positionnements de TOUTES les roadmaps qui ont un questionnaire, roadmap par défaut d'abord. */
    @Test
    void theOverviewListsThePlacementOfEveryRoadmapWithAQuestionnaire() throws Exception {
        mvc.perform(get("/api/placement/all").cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].roadmapId", Matchers.contains("ai-engineer", DATA)))
                .andExpect(jsonPath("$[0].defaultRoadmap").value(true))
                .andExpect(jsonPath("$[0].result").doesNotExist())
                .andExpect(jsonPath("$[1].result").doesNotExist());

        submit(DATA, answers("llm-apps", 5, 5, 0, 0)).andExpect(status().isOk());
        mvc.perform(post("/api/placement/skip").cookie(session)).andExpect(status().isOk());

        mvc.perform(get("/api/placement/all").cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].roadmapTitle").isNotEmpty())
                .andExpect(jsonPath("$[0].result").doesNotExist())
                .andExpect(jsonPath("$[0].skippedAt").isNotEmpty())
                .andExpect(jsonPath("$[1].roadmapId").value(DATA))
                .andExpect(jsonPath("$[1].defaultRoadmap").value(false))
                .andExpect(jsonPath("$[1].result.level.id").value("QUANTITATIVE"))
                .andExpect(jsonPath("$[1].skippedAt").doesNotExist());
    }
}
