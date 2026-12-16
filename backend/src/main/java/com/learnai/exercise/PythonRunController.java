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

    public PythonRunController(PythonRunService service) {
        this.service = service;
    }

    @PostMapping("/api/exercises/{exerciseId}/run")
    public PythonRunResult run(@AuthenticationPrincipal String userId, @PathVariable String exerciseId,
                               @RequestBody(required = false) CodeSubmission submission) {
        return service.run(userId, exerciseId, submission == null ? null : submission.code());
    }
}
