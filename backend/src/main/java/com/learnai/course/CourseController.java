package com.learnai.course;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/courses")
public class CourseController {

    private final CourseService courseService;
    public CourseController(CourseService courseService) {
        this.courseService = courseService;
    }

    /** Cours de la roadmap : 403 s'il est verrouillé pour l'apprenant, 404 s'il n'existe pas. */
    @GetMapping("/{courseId}")
    public CourseResponse course(@AuthenticationPrincipal String userId, @PathVariable String courseId) {
        return courseService.courseFor(userId, courseId);
    }

    /**
     * Récapitulatif du cours (story #94) : titres et points clés de chaque section, sans le Markdown ; mêmes
     * 403/404 que le cours. Consulter le récapitulatif ne marque aucune section lue.
     */
    @GetMapping("/{courseId}/takeaways")
    public CourseTakeaways takeaways(@AuthenticationPrincipal String userId, @PathVariable String courseId) {
        return courseService.takeawaysFor(userId, courseId);
    }
}
