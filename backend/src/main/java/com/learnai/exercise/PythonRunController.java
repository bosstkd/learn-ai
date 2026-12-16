package com.learnai.exercise;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Story #250 (authentifié) : {@code POST /api/exercises/{exerciseId}/run {code}} exécute le code de l'apprenant dans
 * le service d'exécution Python isolé et renvoie sorties standard/erreur séparées ({@link PythonRunResult}).
 */
@RestController
public class PythonRunController {

    private final PythonRunService service;
    private final ExerciseValidationService validation;

    public PythonRunController(PythonRunService service, ExerciseValidationService validation) {
        this.service = service;
        this.validation = validation;
    }

    /**
     * Story #251 : {@code POST /api/exercises/{exerciseId}/validate {code}} fait passer le code aux tests CACHÉS de
     * l'exercice ; tout autre champ du corps (« passed », résultats…) est ignoré : seul le serveur décide.
     */
    @PostMapping("/api/exercises/{exerciseId}/validate")
    public ExerciseValidationResult validate(@AuthenticationPrincipal String userId, @PathVariable String exerciseId,
                                             @RequestBody(required = false) CodeSubmission submission) {
        return validation.validate(userId, exerciseId, submission == null ? null : submission.code());
    }

    @PostMapping("/api/exercises/{exerciseId}/run")
    public PythonRunResult run(@AuthenticationPrincipal String userId, @PathVariable String exerciseId,
                               @RequestBody(required = false) CodeSubmission submission) {
        return service.run(userId, exerciseId, submission == null ? null : submission.code());
    }
}
