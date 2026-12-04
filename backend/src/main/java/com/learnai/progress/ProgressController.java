package com.learnai.progress;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Écritures de progression exposées sous {@code /api/courses} (le package {@code course} ne dépend pas de
 * {@code progress} : pas de cycle, voir {@code PackageDependenciesTest}).
 */
@RestController
@RequestMapping("/api/courses")
public class ProgressController {

    private final ProgressService progressService;

    public ProgressController(ProgressService progressService) {
        this.progressService = progressService;
    }

    /** Marque le cours comme commencé (écrit {@code course_progress}) ; idempotent ; 403/404 comme la lecture. */
    @PostMapping("/{courseId}/start")
    public CourseStart start(@AuthenticationPrincipal String userId, @PathVariable String courseId) {
        return progressService.start(userId, courseId);
    }
}
