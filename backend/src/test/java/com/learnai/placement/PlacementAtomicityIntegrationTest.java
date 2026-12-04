package com.learnai.placement;

import static com.learnai.placement.PlacementAnswers.answers;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.learnai.progress.CourseProgress;
import com.learnai.progress.CourseProgressRepository;
import com.learnai.roadmap.RoadmapResponse;
import com.learnai.roadmap.RoadmapResponse.CourseView;
import com.learnai.roadmap.RoadmapService;
import com.learnai.roadmap.Status;
import com.learnai.support.InMemoryMongo;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/**
 * Le positionnement s'enregistre sans transaction MongoDB : une erreur d'écriture ne doit jamais laisser une
 * partie des cours validés et l'autre non.
 */
@SpringBootTest
class PlacementAtomicityIntegrationTest {

    private static final String USER = "0123456789abcdef01234567";

    @DynamicPropertySource
    static void mongoProperties(DynamicPropertyRegistry registry) {
        InMemoryMongo.register(registry);
    }

    @MockitoSpyBean
    private PlacementResultRepository resultRepository;

    @MockitoSpyBean
    private CourseProgressRepository progressRepository;

    @Autowired
    private PlacementService placementService;

    @Autowired
    private RoadmapService roadmapService;

    @BeforeEach
    @AfterEach
    void clean() {
        reset(resultRepository, progressRepository);
        resultRepository.deleteAll();
        progressRepository.deleteAll();
    }

    private List<Status> courseStatuses() {
        RoadmapResponse roadmap = roadmapService.roadmapFor(USER);
        return roadmap.steps().stream().flatMap(s -> s.courses().stream()).map(CourseView::status).toList();
    }

    @Test
    void aFailedSaveLeavesThePreviousPlacementEntirelyInPlace() {
        placementService.submit(USER, null, answers("llm-apps", 5, 5, 0, 0));
        List<Status> before = courseStatuses();
        assertThat(roadmapService.roadmapFor(USER).progress().validatedCourses()).isEqualTo(8);

        doThrow(new DataAccessResourceFailureException("connection lost")).when(resultRepository).save(any());
        // Le nouveau passage annulerait les 8 validations et en ajouterait 16 : rien de tout cela ne doit être appliqué.
        assertThatThrownBy(() -> placementService.submit(USER, null, answers("llm-apps", 5, 5, 5, 5)))
                .isInstanceOf(DataAccessResourceFailureException.class);
        assertThatThrownBy(() -> placementService.submit(USER, null, answers("llm-apps", 0, 0, 0, 0)))
                .isInstanceOf(DataAccessResourceFailureException.class);

        assertThat(courseStatuses()).isEqualTo(before);
        assertThat(progressRepository.findByUserId(USER)).isEmpty();
        assertThat(placementService.resultFor(USER, null).level().id()).isEqualTo("QUANTITATIVE");
    }

    @Test
    void aSubmissionIsASingleWriteThatNeverTouchesCourseProgress() {
        placementService.submit(USER, null, answers("llm-apps", 5, 5, 0, 0));
        // Retake : annulation des 8 anciennes validations et application des 16 nouvelles, en une écriture.
        placementService.submit(USER, null, answers("llm-apps", 5, 5, 5, 5));

        verify(resultRepository, times(2)).save(any());
        verify(progressRepository, never()).save(any());
        verify(progressRepository, never()).saveAll(any());
        verify(progressRepository, never()).insert(any(CourseProgress.class));
        verify(progressRepository, never()).delete(any());
        verify(progressRepository, never()).deleteAll(any());
        assertThat(roadmapService.roadmapFor(USER).progress().validatedCourses()).isEqualTo(16);
    }

    @Test
    void aFailedFirstPlacementValidatesNothing() {
        doThrow(new DataAccessResourceFailureException("connection lost")).when(resultRepository).save(any());
        assertThatThrownBy(() -> placementService.submit(USER, null, answers("llm-apps", 5, 5, 5, 5)))
                .isInstanceOf(DataAccessResourceFailureException.class);
        assertThat(roadmapService.roadmapFor(USER).progress().validatedCourses()).isZero();
        assertThat(roadmapService.roadmapFor(USER).placement()).isNull();
        assertThat(progressRepository.findByUserId(USER)).isEmpty();
    }
}
