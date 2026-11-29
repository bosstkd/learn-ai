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

    public CourseService(RoadmapService roadmapService, CourseContentRepository contentRepository) {
        this.roadmapService = roadmapService;
        this.contentRepository = contentRepository;
    }

    /**
     * Renvoie le cours et ses sections s'il est accessible à l'apprenant (le contenu n'est lu qu'après le
     * contrôle d'accès).
     *
     * @throws CourseNotFoundException cours inconnu de la roadmap
     * @throws CourseLockedException   cours verrouillé (étape précédente non validée)
     */
    public CourseResponse courseFor(String userId, String courseId) {
        return find(roadmapService.roadmapFor(userId), courseId,
                id -> contentRepository.findById(id).map(CourseContent::getSections).orElse(List.of()));
    }

    static CourseResponse find(RoadmapResponse roadmap, String courseId,
                               Function<String, List<CourseSection>> sectionsOf) {
        for (StepView step : roadmap.steps()) {
            for (CourseView course : step.courses()) {
                if (course.id().equals(courseId)) {
                    if (course.status() == Status.LOCKED) {
                        throw new CourseLockedException(step.missingPrerequisites());
                    }
                    List<CourseSection> sections = sectionsOf.apply(course.id());
                    int reading = sections.stream().mapToInt(CourseSection::readingMinutes).sum();
                    return new CourseResponse(course.id(), step.id(), step.title(), course.order(), course.title(),
                            course.summary(), course.durationMinutes(), course.status(), reading, sections);
                }
            }
        }
        throw new CourseNotFoundException();
    }
}
