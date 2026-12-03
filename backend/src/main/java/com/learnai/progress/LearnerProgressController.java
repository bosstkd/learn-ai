package com.learnai.progress;

import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Progression de lecture d'un cours ({@code /api/progress}, story #25). */
@RestController
@RequestMapping("/api/progress")
public class LearnerProgressController {

    private final ProgressService progressService;

    public LearnerProgressController(ProgressService progressService) {
        this.progressService = progressService;
    }

    /**
     * Enregistre la section ouverte {@code {section}} comme dernière section du cours et la marque lue
     * (idempotent) ; 400 si {@code section} absent ou &lt; 1, 403/404 comme la lecture du cours, 404
     * {@code Section not found.} si le cours n'a pas cette section.
     */
    @PutMapping("/{courseId}")
    public CourseResume recordSection(@AuthenticationPrincipal String userId, @PathVariable String courseId,
                                      @Valid @RequestBody SectionVisit visit) {
        return progressService.recordSection(userId, courseId, visit.section());
    }
}
