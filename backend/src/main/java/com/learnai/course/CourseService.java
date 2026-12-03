package com.learnai.course;

import com.learnai.roadmap.RoadmapResponse;
import com.learnai.roadmap.RoadmapResponse.CourseView;
import com.learnai.roadmap.RoadmapResponse.StepView;
import com.learnai.roadmap.RoadmapService;
import com.learnai.roadmap.Status;
import java.util.List;
import java.util.function.Function;
import org.springframework.stereotype.Service;

/** Contrôle d'accès aux cours : s'appuie sur les règles de déblocage de {@link RoadmapService#build}. */
@Service
public class CourseService {

    private final RoadmapService roadmapService;
    private final CourseContentRepository contentRepository;
    private final CourseReadingService readingService;
    private final CourseReviews reviews;

    public CourseService(RoadmapService roadmapService, CourseContentRepository contentRepository,
                         CourseReadingService readingService, CourseReviews reviews) {
        this.reviews = reviews;
        this.roadmapService = roadmapService;
        this.contentRepository = contentRepository;
        this.readingService = readingService;
    }

    /**
     * Renvoie le cours et ses sections s'il est accessible à l'apprenant (le contenu n'est lu qu'après le
     * contrôle d'accès), avec les sections déjà lues par l'apprenant.
     *
     * Le cours est cherché dans la roadmap qui le contient ({@link RoadmapService#roadmapForCourse}).
     *
     * @throws CourseNotFoundException cours inconnu
     * @throws CourseLockedException   cours verrouillé (modules prérequis non validés)
     */
    public CourseResponse courseFor(String userId, String courseId) {
        return find(roadmapService.roadmapForCourse(userId, courseId), courseId,
                id -> contentRepository.findById(id).map(CourseContent::getSections).orElse(List.of()))
                .withReadSections(readingService.readSections(userId, courseId))
                .withReview(reviews.of(courseId));
    }

    /**
     * Contrôle d'accès commun aux endpoints de cours et d'examen : localise le cours dans la roadmap de
     * l'apprenant et refuse l'accès s'il est verrouillé (un cours déjà commencé ou validé reste accessible).
     *
     * @throws CourseNotFoundException cours inconnu de la roadmap
     * @throws CourseLockedException   cours verrouillé (modules prérequis non validés)
     */
    public static AccessibleCourse requireAccessible(RoadmapResponse roadmap, String courseId) {
        for (StepView step : roadmap.steps()) {
            for (CourseView course : step.courses()) {
                if (course.id().equals(courseId)) {
                    if (course.status() == Status.LOCKED) {
                        throw new CourseLockedException(step.missingPrerequisites());
                    }
                    return new AccessibleCourse(step, course);
                }
            }
        }
        throw new CourseNotFoundException();
    }

    static CourseResponse find(RoadmapResponse roadmap, String courseId,
                               Function<String, List<CourseSection>> sectionsOf) {
        AccessibleCourse access = requireAccessible(roadmap, courseId);
        StepView step = access.step();
        CourseView course = access.course();
        List<CourseSection> sections = sectionsOf.apply(course.id());
        return new CourseResponse(course.id(), step.id(), step.title(), course.order(), course.title(),
                course.summary(), course.durationMinutes(), course.status(), sections, course.duration());
    }

    /** Cours accessible et l'étape (module) qui le contient. */
    public record AccessibleCourse(StepView step, CourseView course) {
    }
}
