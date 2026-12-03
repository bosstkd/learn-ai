package com.learnai.exam;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Examen de fin de cours (authentifié) : 404 cours ou examen inconnu, 403 cours verrouillé ou sections non lues.
 * Routes (story #22) : {@code GET /api/exams/{courseId}} (tirage), {@code POST /api/exams/{courseId}/attempts}
 * (correction), {@code GET /api/exams/{courseId}/attempts} (historique).
 */
@RestController
public class ExamController {

    private final ExamService examService;

    public ExamController(ExamService examService) {
        this.examService = examService;
    }

    /** Questions de l'examen, sans les bonnes réponses. */
    @GetMapping("/api/exams/{courseId}")
    public ExamResponse exam(@AuthenticationPrincipal String userId, @PathVariable String courseId) {
        return examService.exam(userId, courseId);
    }

    /** Tentatives précédentes (10 dernières), statistiques et prochaine révision espacée ; 404 examen inconnu. */
    @GetMapping("/api/exams/{courseId}/attempts")
    public ExamHistory history(@AuthenticationPrincipal String userId, @PathVariable String courseId) {
        return examService.history(userId, courseId);
    }

    /** Corrige les réponses ; si l'examen est réussi, le cours est validé (modules débloqués renvoyés). */
    @PostMapping("/api/exams/{courseId}/attempts")
    public ExamResult submit(@AuthenticationPrincipal String userId, @PathVariable String courseId,
                             @RequestBody ExamRequest request) {
        return examService.submit(userId, courseId, request.answers());
    }
}
