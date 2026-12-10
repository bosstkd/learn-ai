package com.learnai.glossary;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Story #145 (ADMIN) : glossaire en ligne. {@code GET /api/admin/glossary} = termes servis + provenance ;
 * {@code POST} {@link GlossaryAdminService.TermRequest} = ajout (201) ; {@code PUT /{id}} = modification ;
 * {@code DELETE /{id}} = retrait d'un terme ajouté (204) ou retour au fichier d'un terme livré modifié (200 + terme).
 */
@RestController
public class GlossaryAdminController {

    private final GlossaryAdminService service;

    public GlossaryAdminController(GlossaryAdminService service) {
        this.service = service;
    }

    @GetMapping("/api/admin/glossary")
    public GlossaryAdminService.Terms list() {
        return service.list();
    }

    @PostMapping("/api/admin/glossary")
    public ResponseEntity<GlossaryAdminService.AdminTerm> create(@AuthenticationPrincipal String userId,
            @RequestBody(required = false) GlossaryAdminService.TermRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(userId, request));
    }

    @PutMapping("/api/admin/glossary/{id}")
    public GlossaryAdminService.AdminTerm update(@AuthenticationPrincipal String userId, @PathVariable String id,
            @RequestBody(required = false) GlossaryAdminService.TermRequest request) {
        return service.update(userId, id, request);
    }

    @DeleteMapping("/api/admin/glossary/{id}")
    public ResponseEntity<GlossaryAdminService.AdminTerm> remove(@PathVariable String id) {
        GlossaryAdminService.AdminTerm reverted = service.remove(id);
        return reverted == null ? ResponseEntity.noContent().build() : ResponseEntity.ok(reverted);
    }
}
