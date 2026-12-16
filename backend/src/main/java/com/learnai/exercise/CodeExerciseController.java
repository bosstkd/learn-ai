package com.learnai.exercise;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Exercice de code de l'examen d'un cours (story #61, authentifié) : {@code GET /api/exams/{courseId}/exercise}
 * (énoncé, code de départ, noms des tests, scores précédents) et {@code POST /api/exams/{courseId}/exercise/runs}
 * {@code {code}} (exécution dans le bac à sable : tests passés sur le total).
 */
@RestController
public class CodeExerciseController {

    private final CodeExerciseService service;
    private final ExerciseValidationService validation;

    public CodeExerciseController(CodeExerciseService service, ExerciseValidationService validation) {
        this.service = service;
        this.validation = validation;
    }

    /** Story #251 : + {@code validation} (bouton « Validate » : tests cachés, service joignable, réussite). */
    @GetMapping("/api/exams/{courseId}/exercise")
    public CodeExerciseView exercise(@AuthenticationPrincipal String userId, @PathVariable String courseId) {
        CodeExerciseView view = service.exercise(userId, courseId);
        return view.withValidation(validation.statusForCourse(userId, courseId));
    }

    @PostMapping("/api/exams/{courseId}/exercise/runs")
    public CodeRunResult run(@AuthenticationPrincipal String userId, @PathVariable String courseId,
                             @RequestBody CodeSubmission submission) {
        return service.run(userId, courseId, submission == null ? null : submission.code());
    }
}
