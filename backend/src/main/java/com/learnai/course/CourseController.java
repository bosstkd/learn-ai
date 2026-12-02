package com.learnai.course;

import com.learnai.progress.CourseStart;
import com.learnai.progress.ProgressService;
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
    private final ProgressService progressService;

    public CourseController(CourseService courseService, ProgressService progressService) {
        this.courseService = courseService;
        this.progressService = progressService;
    }

    /** Cours de la roadmap : 403 s'il est verrouillé pour l'apprenant, 404 s'il n'existe pas. */
    @GetMapping("/{courseId}")
    public CourseResponse course(@AuthenticationPrincipal String userId, @PathVariable String courseId) {
        return courseService.courseFor(userId, courseId);
    }

    /** Marque le cours comme commencé (écrit {@code course_progress}) ; idempotent ; 403/404 comme la lecture. */
    @PostMapping("/{courseId}/start")
    public CourseStart start(@AuthenticationPrincipal String userId, @PathVariable String courseId) {
        return progressService.start(userId, courseId);
    }
}
