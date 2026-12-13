package com.learnai.glossary;

import com.learnai.i18n.ContentLocale;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Story #140 : glossaire (authentifié, lecture seule, rien écrit ; termes livrés + saisis en ligne, story #145). {@code GET /api/glossary?q=} = recherche par
 * terme ANGLAIS (vide = tout le glossaire) ; {@code GET /api/glossary/{term}} = un terme (forme anglaise ou id ;
 * 404 {@code GLOSSARY_TERM_NOT_FOUND}). Définitions dans la langue résolue ({@code X-Content-Language} > compte >
 * Accept-Language > anglais), avec le rapport {@code localization}.
 */
@RestController
public class GlossaryController {

    private final GlossaryCatalog catalog;

    public GlossaryController(GlossaryCatalog catalog) {
        this.catalog = catalog;
    }

    @GetMapping("/api/glossary")
    public GlossaryResponse search(@RequestParam(required = false) String q) {
        List<Glossary.Entry> found = catalog.glossary().search(q);
        return new GlossaryResponse(q == null ? "" : q.strip(), found.size(), found.stream().map(GlossaryController::served).toList());
    }

    @GetMapping("/api/glossary/{term}")
    public GlossaryResponse.Term term(@PathVariable String term) {
        return catalog.glossary().find(term).map(GlossaryController::served)
                .orElseThrow(GlossaryTermNotFoundException::new);
    }

    static GlossaryResponse.Term served(Glossary.Entry e) {
        return new GlossaryResponse.Term(e.id(), e.term(), e.englishForms(), e.frenchTerm(),
                ContentLocale.text("glossary:" + e.id() + ".definition", e.definition()), e.frenchForms());
    }
}
