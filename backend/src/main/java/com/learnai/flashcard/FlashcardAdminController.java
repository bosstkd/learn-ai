package com.learnai.flashcard;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Story #30 : flashcards d'un cours ({@link FlashcardAdminService}) ; rôle ADMIN exigé ({@code /api/admin/**}). */
@RestController
@RequestMapping("/api/admin/flashcards")
public class FlashcardAdminController {

    private final FlashcardAdminService admin;

    public FlashcardAdminController(FlashcardAdminService admin) {
        this.admin = admin;
    }

    @GetMapping
    public FlashcardAdminService.Deck deck(@RequestParam String courseId) {
        return admin.deck(courseId);
    }

    @PostMapping
    public ResponseEntity<FlashcardAdminService.CardView> create(@RequestBody FlashcardAdminService.CardRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(admin.create(request));
    }

    @PutMapping("/{courseId}/{cardId}")
    public FlashcardAdminService.CardView update(@PathVariable String courseId, @PathVariable String cardId,
                                                 @RequestBody FlashcardAdminService.CardRequest request) {
        return admin.update(courseId, cardId, request);
    }

    @DeleteMapping("/{courseId}/{cardId}")
    public ResponseEntity<Void> delete(@PathVariable String courseId, @PathVariable String cardId) {
        admin.delete(courseId, cardId);
        return ResponseEntity.noContent().build();
    }
}
