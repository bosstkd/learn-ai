package com.learnai.exam;

import com.learnai.exercise.CodeExerciseCatalog;
import com.learnai.user.LearnerTimeZones;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * Examen de fin de cours (authentifié) : 404 cours ou examen inconnu, 403 cours verrouillé ou sections non lues.
 * Routes (story #22) : {@code GET /api/exams/{courseId}} (tirage), {@code POST /api/exams/{courseId}/attempts}
 * (correction), {@code GET /api/exams/{courseId}/attempts} (historique), {@code GET /api/exams/{courseId}/attempts/latest}
 * (correction de la dernière tentative, story #113).
 */
@RestController
public class ExamController {

    private final ExamService examService;
    private final CodeExerciseCatalog exercises;

    public ExamController(ExamService examService, CodeExerciseCatalog exercises) {
        this.examService = examService;
        this.exercises = exercises;
    }

    /** Story #61 : signale l'exercice de code du cours (l'interface ne le demande que s'il existe). */
    private ExamResponse withExercise(ExamResponse response) {
        return response.withCodeExercise(exercises.find(response.courseId()).isPresent());
    }

    /** Questions de l'examen, sans les bonnes réponses. */
    @GetMapping("/api/exams/{courseId}")
    public ExamResponse exam(@AuthenticationPrincipal String userId, @PathVariable String courseId) {
        return withExercise(examService.exam(userId, courseId));
    }

    /**
     * Story #130 : textes du tirage en cours dans la langue du contenu (changement de langue avant l'envoi), sans
     * nouveau tirage ; 409 s'il n'y a plus de tirage en cours.
     */
    @GetMapping("/api/exams/{courseId}/draw")
    public ExamResponse currentDraw(@AuthenticationPrincipal String userId, @PathVariable String courseId) {
        return withExercise(examService.currentDraw(userId, courseId));
    }

    /** Tentatives précédentes (10 dernières), statistiques et prochaine révision espacée ; 404 examen inconnu. */
    @GetMapping("/api/exams/{courseId}/attempts")
    public ExamHistory history(@AuthenticationPrincipal String userId, @PathVariable String courseId) {
        return examService.history(userId, courseId);
    }

    /** Correction de la dernière tentative (story #113) ; 404 {@code No exam correction to show.} s'il n'y en a pas. */
    @GetMapping("/api/exams/{courseId}/attempts/latest")
    public LatestExamCorrection latestCorrection(@AuthenticationPrincipal String userId,
                                                 @PathVariable String courseId) {
        LatestExamCorrection latest = examService.latestCorrection(userId, courseId);
        return new LatestExamCorrection(withExercise(latest.exam()), latest.answers(), latest.result(),
                latest.attemptedAt(), latest.questionsSource());
    }

    /**
     * Corrige les réponses ; si l'examen est réussi, le cours est validé (modules débloqués renvoyés). Story #112 :
     * les flashcards des questions posées sont programmées dans le fuseau {@code X-Time-Zone} (400 s'il est invalide).
     */
    @PostMapping("/api/exams/{courseId}/attempts")
    public ExamResult submit(@AuthenticationPrincipal String userId, @PathVariable String courseId,
                             @RequestBody ExamRequest request,
                             @RequestHeader(value = LearnerTimeZones.HEADER, required = false) String timeZone) {
        return examService.submit(userId, courseId, request.answers(), timeZone);
    }
}
