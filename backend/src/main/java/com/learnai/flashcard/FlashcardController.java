package com.learnai.flashcard;

import com.learnai.user.LearnerTimeZones;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Révisions par répétition espacée (authentifié) : {@code GET /api/reviews/due?roadmapId=} (cartes dues du jour)
 * et {@code POST /api/reviews/{cardId}} {@code {rating}} (auto-évaluation AGAIN|HARD|GOOD|EASY). En-tête facultatif
 * {@code X-Time-Zone} : fuseau IANA du navigateur, qui définit le « jour » de l'apprenant (story #94).
 */
@RestController
public class FlashcardController {

    private final FlashcardService service;
    private final ReviewSessions sessions;

    public FlashcardController(FlashcardService service, ReviewSessions sessions) {
        this.service = service;
        this.sessions = sessions;
    }

    @GetMapping("/api/reviews/due")
    public DueFlashcards due(@AuthenticationPrincipal String userId,
                             @RequestParam(required = false) String roadmapId,
                             @RequestHeader(value = LearnerTimeZones.HEADER, required = false) String timeZone) {
        DueFlashcards due = service.due(userId, roadmapId, timeZone).withTiming(sessions.calibration());
        // Story #126 : une séance avec des cartes est ouverte côté serveur (durée mesurée par le serveur).
        return due.cards().isEmpty() ? due : due.withSession(sessions.start(userId, due.roadmapId()).id());
    }

    @PostMapping("/api/reviews/{cardId}")
    public FlashcardService.ReviewOutcome review(@AuthenticationPrincipal String userId, @PathVariable String cardId,
                                                 @RequestBody(required = false) ReviewRequest request,
                                                 @RequestHeader(value = LearnerTimeZones.HEADER, required = false)
                                                 String timeZone) {
        return service.review(userId, cardId, request == null ? null : request.rating(), timeZone);
    }

    /**
     * Story #132 : textes des cartes {@code ids} (séparés par des virgules) dans la langue de la requête, sans
     * nouvelle séance ni écriture (changement de langue pendant une révision).
     */
    @GetMapping("/api/reviews/cards")
    public CardTexts texts(@AuthenticationPrincipal String userId,
                           @RequestParam(required = false) String roadmapId,
                           @RequestParam(required = false) java.util.List<String> ids) {
        return service.texts(userId, roadmapId, ids);
    }

    public record ReviewRequest(String rating) {
    }
}
