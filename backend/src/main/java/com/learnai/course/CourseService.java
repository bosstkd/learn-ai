package com.learnai.course;

import com.learnai.roadmap.RoadmapResponse;
import com.learnai.roadmap.RoadmapResponse.CourseView;
import com.learnai.roadmap.RoadmapResponse.StepView;
import com.learnai.roadmap.RoadmapService;
import com.learnai.roadmap.Status;
import org.springframework.stereotype.Service;

/** Contrôle d'accès aux cours : s'appuie sur les règles de déblocage de {@link RoadmapService#build}. */
@Service
public class CourseService {

    private final RoadmapService roadmapService;

    public CourseService(RoadmapService roadmapService) {
        this.roadmapService = roadmapService;
    }

    /**
     * Renvoie le cours s'il est accessible à l'apprenant.
     *
     * @throws CourseNotFoundException cours inconnu de la roadmap
     * @throws CourseLockedException   cours verrouillé (étape précédente non validée)
     */
    public CourseResponse courseFor(String userId, String courseId) {
        return find(roadmapService.roadmapFor(userId), courseId);
    }

    static CourseResponse find(RoadmapResponse roadmap, String courseId) {
        for (StepView step : roadmap.steps()) {
            for (CourseView course : step.courses()) {
                if (course.id().equals(courseId)) {
                    if (course.status() == Status.LOCKED) {
                        throw new CourseLockedException(step.missingPrerequisites());
                    }
                    return new CourseResponse(course.id(), step.id(), step.title(), course.order(), course.title(),
                            course.summary(), course.durationMinutes(), course.status());
                }
            }
        }
        throw new CourseNotFoundException();
    }
}
