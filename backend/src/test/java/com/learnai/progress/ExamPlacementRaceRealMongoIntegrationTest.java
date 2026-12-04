package com.learnai.progress;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.reset;

import com.learnai.course.CourseLockedException;
import com.learnai.placement.PlacementResult;
import com.learnai.placement.PlacementResultRepository;
import com.learnai.roadmap.ProgressStatus;
import com.learnai.roadmap.RoadmapResponse;
import com.learnai.roadmap.RoadmapService;
import com.learnai.support.RealMongo;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/**
 * Course validation par examen / nouveau positionnement sur un VRAI MongoDB (story #89) : le nouveau positionnement
 * est enregistré EXACTEMENT entre l'écriture de la validation et la relecture de contrôle (annulation : suppression
 * ou rétablissement conditionnels sur {@code updatedAt}, dates BSON à la milliseconde), ou juste après la relecture
 * (fenêtre résiduelle : la validation est gardée, et l'état final est celui de l'ordre séquentiel « examen puis
 * positionnement », qui garde lui aussi la validation). Ignoré sans Docker ni serveur externe ; exécuté par la CI et
 * par scripts/real-mongo-tests.sh.
 */
@EnabledIf("com.learnai.support.RealMongo#available")
@SpringBootTest
class ExamPlacementRaceRealMongoIntegrationTest {

    private static final String USER = "0123456789abcdef0123race";
    private static final String SEQUENTIAL = "0123456789abcdef0123sequ";
    private static final String COURSE = "math-linear-algebra"; // accessible seulement grâce au module Python
    private static final List<String> PYTHON = List.of("python-basics", "python-data-structures",
            "python-oop-and-modules", "python-numpy-pandas");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        RealMongo.register(registry);
    }

    @Autowired
    private ProgressService progressService;

    @MockitoSpyBean
    private RoadmapService roadmapService;

    @Autowired
    private PlacementResultRepository placements;

    @Autowired
    private CourseProgressRepository progress;

    @BeforeEach
    @AfterEach
    void clean() {
        reset(roadmapService);
        progress.deleteAll();
        placements.deleteAll();
    }

    private static PlacementResult placementValidating(String user, List<String> courses) {
        return new PlacementResult(PlacementResult.key(user, null), "q", null, Map.of(), "goal", "PROGRAMMER",
                "Programmer", List.of(), courses.stream().map(c -> new PlacementResult.CourseRef(c, c)).toList(),
                null, Instant.now(), null);
    }

    /** Le nouveau positionnement (plus rien de validé) est enregistré juste AVANT la relecture de contrôle. */
    private void newPlacementBeforeTheRecheck() {
        doAnswer(invocation -> {
            placements.save(placementValidating(USER, List.of()));
            return invocation.callRealMethod();
        }).when(roadmapService).placementCoursesForCourse(eq(USER), eq(COURSE));
    }

    @Test
    void aPlacementSavedBetweenTheWriteAndTheRecheckCancelsTheValidation() {
        placements.save(placementValidating(USER, PYTHON));
        newPlacementBeforeTheRecheck();

        assertThatThrownBy(() -> progressService.validateByExam(USER, COURSE))
                .isInstanceOf(CourseLockedException.class);
        assertThat(progress.findByUserIdAndCourseId(USER, COURSE)).isEmpty(); // document créé puis supprimé
        assertThat(roadmapService.roadmapFor(USER).steps().get(1).status().name()).isEqualTo("LOCKED");
    }

    @Test
    void theCancellationRestoresTheStartedDocumentToTheMillisecond() {
        placements.save(placementValidating(USER, PYTHON));
        Instant startedAt = Instant.parse("2026-01-01T10:11:12.345Z");
        // Cours commencé dans un autre onglet juste après la lecture initiale (un cours commencé avant la lecture
        // resterait accessible) : c'est ce document que l'annulation doit rétablir.
        doAnswer(invocation -> {
            Object roadmap = invocation.callRealMethod();
            progress.save(new CourseProgress(USER, COURSE, ProgressStatus.STARTED, startedAt));
            return roadmap;
        }).when(roadmapService).learnerRoadmapForCourse(eq(USER), eq(COURSE));
        newPlacementBeforeTheRecheck();

        assertThatThrownBy(() -> progressService.validateByExam(USER, COURSE))
                .isInstanceOf(CourseLockedException.class);
        CourseProgress restored = progress.findByUserIdAndCourseId(USER, COURSE).orElseThrow();
        assertThat(restored.getStatus()).isEqualTo(ProgressStatus.STARTED);
        assertThat(restored.getUpdatedAt()).isEqualTo(startedAt);
        assertThat(progress.findByUserId(USER)).hasSize(1);
    }

    @Test
    void aPlacementSavedAfterTheRecheckEndsLikeTheSequentialOrderExamThenPlacement() {
        placements.save(placementValidating(USER, PYTHON));
        doAnswer(invocation -> {
            Object placementCourses = invocation.callRealMethod();
            placements.save(placementValidating(USER, List.of())); // juste APRÈS la relecture
            return placementCourses;
        }).when(roadmapService).placementCoursesForCourse(eq(USER), eq(COURSE));

        CourseValidation raced = progressService.validateByExam(USER, COURSE);

        // Ordre séquentiel équivalent, sans course : examen réussi, puis nouveau positionnement.
        placements.save(placementValidating(SEQUENTIAL, PYTHON));
        CourseValidation sequential = progressService.validateByExam(SEQUENTIAL, COURSE);
        placements.save(placementValidating(SEQUENTIAL, List.of()));

        assertThat(raced).isEqualTo(sequential); // même réponse à l'apprenant
        assertThat(statuses(roadmapService.roadmapFor(USER))).isEqualTo(statuses(roadmapService.roadmapFor(SEQUENTIAL)));
        assertThat(progress.findByUserIdAndCourseId(USER, COURSE).orElseThrow().getStatus())
                .isEqualTo(ProgressStatus.VALIDATED);
    }

    /** Statut de chaque étape et de chaque cours, dans l'ordre du parcours. */
    private static Map<String, String> statuses(RoadmapResponse roadmap) {
        Map<String, String> all = new LinkedHashMap<>();
        for (RoadmapResponse.StepView step : roadmap.steps()) {
            all.put(step.id(), step.status().name());
            step.courses().forEach(c -> all.put(c.id(), c.status().name() + "/" + c.validatedByPlacement()));
        }
        all.put("progress", roadmap.progress().toString());
        return all;
    }
}
