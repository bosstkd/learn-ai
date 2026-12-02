package com.learnai.course;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.learnai.placement.PlacementResultRepository;
import com.learnai.placement.PlacementSkipRepository;
import com.learnai.progress.CourseProgressRepository;
import com.learnai.roadmap.CourseRepository;
import com.learnai.roadmap.RoadmapRepository;
import com.learnai.roadmap.RoadmapSeeder;
import com.learnai.roadmap.StepRepository;
import com.learnai.support.Accounts;
import com.learnai.support.InMemoryMongo;
import com.learnai.support.RecordingMailer;
import com.learnai.support.Sessions;
import com.learnai.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Contrôle d'accès d'un cours : la structure de la roadmap est en cache ; seules la progression et le résultat
 * de positionnement de l'apprenant sont lus à chaque requête.
 */
@SpringBootTest
@AutoConfigureMockMvc
class CourseAccessQueriesIntegrationTest {

    @DynamicPropertySource
    static void mongoProperties(DynamicPropertyRegistry registry) {
        InMemoryMongo.register(registry);
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private RecordingMailer mailer;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoadmapSeeder seeder;

    @MockitoSpyBean
    private RoadmapRepository roadmapRepository;

    @MockitoSpyBean
    private StepRepository stepRepository;

    @MockitoSpyBean
    private CourseRepository courseRepository;

    @MockitoSpyBean
    private CourseProgressRepository progressRepository;

    @MockitoSpyBean
    private PlacementResultRepository placementRepository;

    @MockitoSpyBean
    private PlacementSkipRepository skipRepository;

    private String token;

    @BeforeEach
    void setUp() throws Exception {
        userRepository.deleteAll();
        progressRepository.deleteAll();
        token = Sessions.token(Accounts.register(mvc, mailer, "ada@example.com", "secret123456"));
        getCourse("python-basics"); // remplit le cache
        clearInvocations(roadmapRepository, stepRepository, courseRepository, progressRepository,
                placementRepository, skipRepository);
    }

    private void getCourse(String courseId) throws Exception {
        mvc.perform(get("/api/courses/" + courseId).cookie(Sessions.cookie(token)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(courseId));
    }

    private void verifyNoStructureQuery() {
        verify(roadmapRepository, never()).findById(anyString());
        verify(stepRepository, never()).findByRoadmapIdOrderByOrderAsc(anyString());
        verify(courseRepository, never()).findByRoadmapIdOrderByOrderAsc(anyString());
        verify(courseRepository, never()).findById(anyString());
    }

    @Test
    void courseAccessReadsOnlyTheLearnerStateOnceTheStructureIsCached() throws Exception {
        for (int i = 0; i < 3; i++) {
            getCourse("python-data-structures");
        }
        verifyNoStructureQuery();
        verify(progressRepository, times(3)).findByUserId(anyString());
        verify(placementRepository, times(3)).findById(anyString());
        verify(skipRepository, never()).findById(anyString());
    }

    @Test
    void reloadingTheRoadmapEvictsTheCache() throws Exception {
        seeder.load(seeder.readDefault());
        clearInvocations(roadmapRepository, stepRepository, courseRepository);

        getCourse("python-basics");
        verify(courseRepository, times(1)).findById("python-basics");
        verify(stepRepository, times(1)).findByRoadmapIdOrderByOrderAsc("ai-engineer");
        verify(courseRepository, times(1)).findByRoadmapIdOrderByOrderAsc("ai-engineer");

        clearInvocations(roadmapRepository, stepRepository, courseRepository);
        getCourse("python-basics");
        verifyNoStructureQuery();
        verify(stepRepository, never()).saveAll(any());
    }
}
