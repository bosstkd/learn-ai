package com.learnai.course;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/courses")
public class CourseController {

    private final CourseService courseService;
    private final CourseReadingService readingService;

    public CourseController(CourseService courseService, CourseReadingService readingService) {
        this.courseService = courseService;
        this.readingService = readingService;
    }

    /** Cours de la roadmap : 403 s'il est verrouillé pour l'apprenant, 404 s'il n'existe pas. */
    @GetMapping("/{courseId}")
    public CourseResponse course(@AuthenticationPrincipal String userId, @PathVariable String courseId) {
        return courseService.courseFor(userId, courseId);
    }

    /**
     * Marque une section comme lue (idempotent) ; 403/404 comme la lecture du cours, 404 {@code Section not found.}
     * si le cours n'a pas cette section. L'examen n'est accessible qu'une fois toutes les sections lues.
     */
    @PostMapping("/{courseId}/sections/{order}/read")
    public CourseReadingProgress markRead(@AuthenticationPrincipal String userId, @PathVariable String courseId,
                                          @PathVariable int order) {
        return readingService.markRead(userId, courseId, order);
    }

}
