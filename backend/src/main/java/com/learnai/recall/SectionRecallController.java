package com.learnai.recall;

import com.learnai.user.LearnerTimeZones;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * Questions de rappel de fin de section (story #56, authentifié) : {@code GET} la question à poser, {@code POST}
 * la réponse (correction immédiate, enregistrée, reportée dans la répétition espacée). Mêmes 403/404 que le cours.
 */
@RestController
public class SectionRecallController {

    private final SectionRecallService service;

    public SectionRecallController(SectionRecallService service) {
        this.service = service;
    }

    @GetMapping("/api/courses/{courseId}/sections/{order}/recall")
    public RecallQuestion question(@AuthenticationPrincipal String userId, @PathVariable String courseId,
                                   @PathVariable int order) {
        return service.question(userId, courseId, order);
    }

    @PostMapping("/api/courses/{courseId}/sections/{order}/recall")
    public RecallResult answer(@AuthenticationPrincipal String userId, @PathVariable String courseId,
                               @PathVariable int order, @RequestBody(required = false) RecallRequest request,
                               @RequestHeader(value = LearnerTimeZones.HEADER, required = false) String timeZone) {
        return service.answer(userId, courseId, order, request, timeZone);
    }
}
