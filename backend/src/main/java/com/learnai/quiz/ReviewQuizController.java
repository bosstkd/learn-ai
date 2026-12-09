package com.learnai.quiz;

import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Story #140 : quiz de révision mixte (authentifié). {@code GET /api/reviews/quiz?roadmapId=&count=} (tirage),
 * {@code GET /api/reviews/quiz/questions?ids=} (textes dans la langue de la requête, rien écrit),
 * {@code POST /api/reviews/quiz/answers {questionId, answer}} (correction d'une question).
 */
@RestController
public class ReviewQuizController {

    private final ReviewQuizService service;

    public ReviewQuizController(ReviewQuizService service) {
        this.service = service;
    }

    @GetMapping("/api/reviews/quiz")
    public ReviewQuiz quiz(@AuthenticationPrincipal String userId, @RequestParam(required = false) String roadmapId,
                           @RequestParam(required = false) Integer count) {
        return service.quiz(userId, roadmapId, count);
    }

    @GetMapping("/api/reviews/quiz/questions")
    public ReviewQuizTexts texts(@AuthenticationPrincipal String userId,
                                 @RequestParam(required = false) String roadmapId,
                                 @RequestParam(required = false) List<String> ids) {
        return service.texts(userId, roadmapId, ids);
    }

    @PostMapping("/api/reviews/quiz/answers")
    public ReviewQuizResult answer(@AuthenticationPrincipal String userId,
                                   @RequestBody(required = false) ReviewQuizRequest request) {
        return service.answer(userId, request);
    }
}
