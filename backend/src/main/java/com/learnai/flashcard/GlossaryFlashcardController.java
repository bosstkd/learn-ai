package com.learnai.flashcard;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Story #60 (authentifié) : ajout d'un terme du glossaire aux flashcards de l'apprenant, en un clic.
 * {@code GET /api/glossary/flashcards} = ids des termes déjà ajoutés ; {@code POST /api/glossary/flashcards {term}}
 * (id ou forme anglaise) => 201 si ajouté, 200 s'il l'était déjà ; 404 {@code GLOSSARY_TERM_NOT_FOUND}.
 * Story #145 : {@code DELETE /api/glossary/flashcards/{term}} (id ou forme anglaise) => 200 {@code {termId, cardId,
 * removed}} (removed faux si le terme n'y était pas ; état de révision gardé) ; 404 terme inconnu.
 */
@RestController
public class GlossaryFlashcardController {

    private final GlossaryFlashcards glossary;

    public GlossaryFlashcardController(GlossaryFlashcards glossary) {
        this.glossary = glossary;
    }

    @GetMapping("/api/glossary/flashcards")
    public GlossaryFlashcards.Terms terms(@AuthenticationPrincipal String userId) {
        return new GlossaryFlashcards.Terms(glossary.termIds(userId));
    }

    @PostMapping("/api/glossary/flashcards")
    public ResponseEntity<GlossaryFlashcards.Added> add(@AuthenticationPrincipal String userId,
                                                         @RequestBody(required = false) AddRequest request) {
        GlossaryFlashcards.Added added = glossary.add(userId, request == null ? null : request.term());
        return ResponseEntity.status(added.added() ? HttpStatus.CREATED : HttpStatus.OK).body(added);
    }

    @DeleteMapping("/api/glossary/flashcards/{term}")
    public GlossaryFlashcards.Removed remove(@AuthenticationPrincipal String userId, @PathVariable String term) {
        return glossary.remove(userId, term);
    }

    public record AddRequest(String term) {
    }
}
