package com.learnai.quiz;

import com.learnai.user.LearnerTimeZones;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Story #48 : quiz de rappel hebdomadaire (authentifié). {@code GET /api/reviews/weekly-quiz?roadmapId=} (quiz de
 * la semaine, créé au premier appel), {@code POST /api/reviews/weekly-quiz/answers {questionId, answer}}
 * (correction d'une question ; bilan à la dernière). En-tête {@code X-Time-Zone} facultatif (jour de la semaine).
 */
@RestController
public class WeeklyQuizController {

    private final WeeklyQuizService service;

    public WeeklyQuizController(WeeklyQuizService service) {
        this.service = service;
    }

    @GetMapping("/api/reviews/weekly-quiz")
    public WeeklyQuizView quiz(@AuthenticationPrincipal String userId,
                               @RequestParam(required = false) String roadmapId,
                               @RequestHeader(name = LearnerTimeZones.HEADER, required = false) String timeZone) {
        return service.current(userId, roadmapId, timeZone);
    }

    @PostMapping("/api/reviews/weekly-quiz/answers")
    public WeeklyQuizResult answer(@AuthenticationPrincipal String userId,
                                   @RequestParam(required = false) String roadmapId,
                                   @RequestHeader(name = LearnerTimeZones.HEADER, required = false) String timeZone,
                                   @RequestBody(required = false) ReviewQuizRequest request) {
        return service.answer(userId, roadmapId, timeZone, request);
    }
}
