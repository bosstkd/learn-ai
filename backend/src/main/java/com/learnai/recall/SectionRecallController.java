package com.learnai.recall;

import com.learnai.course.CourseViews;
import com.learnai.user.LearnerTimeZones;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Mini-quiz de rappel de fin de section (story #56/#28, authentifié) : {@code GET} les questions à poser, {@code POST}
 * la réponse (correction immédiate, enregistrée, reportée dans la répétition espacée). Mêmes 403/404 que le cours.
 */
@RestController
public class SectionRecallController {

    private final SectionRecallService service;

    public SectionRecallController(SectionRecallService service) {
        this.service = service;
    }

    @GetMapping("/api/courses/{courseId}/sections/{order}/recall")
    public RecallQuiz quiz(@AuthenticationPrincipal String userId, @PathVariable String courseId,
                           @PathVariable int order) {
        return service.quiz(userId, courseId, order);
    }

    /** Story #125 : rappel « livre fermé » démarré (section masquée) ; vérifié par le serveur à chaque réponse. */
    @PostMapping("/api/courses/{courseId}/sections/{order}/recall/start")
    public ClosedBookStart start(@AuthenticationPrincipal String userId, @PathVariable String courseId,
                                 @PathVariable int order,
                                 @RequestHeader(value = CourseViews.HEADER, required = false) String viewId) {
        return service.start(userId, courseId, order, CourseViews.normalize(viewId));
    }

    /**
     * Story #126 : l'onglet ({@code X-View-Id}) quitte le cours => il n'affiche plus de section (204 ; sans
     * en-tête valide, rien n'est fait).
     */
    @DeleteMapping("/api/courses/{courseId}/view")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void leave(@AuthenticationPrincipal String userId, @PathVariable String courseId,
                      @RequestHeader(value = CourseViews.HEADER, required = false) String viewId) {
        String view = CourseViews.normalize(viewId);
        if (view != null) {
            service.leave(userId, courseId, view);
        }
    }

    /**
     * Story #138 : battement de l'onglet ({@code X-View-Id}) qui affiche toujours la section {@code section}, envoyé
     * toutes les minutes : un onglet fermé sans signal de départ cesse de compter après
     * {@link ClosedBookSessions#VIEW_LIVENESS} (204 ; sans en-tête valide, rien n'est fait ; 400 section invalide).
     */
    @PutMapping("/api/courses/{courseId}/view")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void heartbeat(@AuthenticationPrincipal String userId, @PathVariable String courseId,
                          @RequestHeader(value = CourseViews.HEADER, required = false) String viewId,
                          @Valid @RequestBody ViewHeartbeat request) {
        String view = CourseViews.normalize(viewId);
        if (view != null) {
            service.heartbeat(userId, courseId, view, request.section());
        }
    }

    /** Story #28 : l'apprenant passe le mini-quiz ; le choix est enregistré. */
    @PostMapping("/api/courses/{courseId}/sections/{order}/recall/skip")
    public RecallSkip skip(@AuthenticationPrincipal String userId, @PathVariable String courseId,
                           @PathVariable int order, @RequestBody(required = false) RecallSkipRequest request) {
        return service.skip(userId, courseId, order, request);
    }

    /**
     * Story #139 : corrections (bonne réponse, explication) des questions {@code ids} (séparées par des virgules)
     * déjà répondues, dans la langue de la requête ; rien n'est écrit.
     */
    @GetMapping("/api/courses/{courseId}/sections/{order}/recall/corrections")
    public RecallCorrections corrections(@AuthenticationPrincipal String userId, @PathVariable String courseId,
                                         @PathVariable int order,
                                         @RequestParam(required = false) java.util.List<String> ids) {
        return service.corrections(userId, courseId, order, ids);
    }

    /** Story #28 : statistiques des mini-quiz du cours pour l'apprenant. */
    @GetMapping("/api/courses/{courseId}/recall/stats")
    public RecallStats stats(@AuthenticationPrincipal String userId, @PathVariable String courseId) {
        return service.stats(userId, courseId);
    }

    @PostMapping("/api/courses/{courseId}/sections/{order}/recall")
    public RecallResult answer(@AuthenticationPrincipal String userId, @PathVariable String courseId,
                               @PathVariable int order, @RequestBody(required = false) RecallRequest request,
                               @RequestHeader(value = LearnerTimeZones.HEADER, required = false) String timeZone) {
        return service.answer(userId, courseId, order, request, timeZone);
    }
}
