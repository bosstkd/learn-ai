package com.learnai.glossary;

import com.learnai.error.ErrorCode;
import com.learnai.error.FieldErrors;
import com.learnai.i18n.LocalizedText;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;

/**
 * Story #145 : ADMINISTRATION du glossaire en ligne ({@code /api/admin/glossary}) : liste des termes servis avec leur
 * provenance, ajout, modification (terme livré ou ajouté) et retrait (terme ajouté) / retour au fichier (terme livré
 * modifié). Les fichiers livrés ne sont jamais modifiés ; les contrôles de traduction des leçons ({@code
 * TechnicalTerms}) n'emploient que les fichiers.
 */
@Service
public class GlossaryAdminService {

    /** Terme vu par l'administration. */
    public record AdminTerm(String id, String term, List<String> englishForms, List<String> frenchForms,
                            String definitionEn, String definitionFr, Glossary.Origin origin, boolean shipped,
                            Instant updatedAt, String updatedBy) {
    }

    /** Liste complète (ordre alphabétique). */
    public record Terms(int total, List<AdminTerm> terms) {
    }

    /** Saisie : 1re forme anglaise = terme (identifiant), 1re forme française = équivalent affiché. */
    public record TermRequest(List<String> englishForms, List<String> frenchForms, String definitionEn,
                              String definitionFr) {
    }

    private final GlossaryCatalog catalog;
    private final MongoTemplate mongo;
    private final Clock clock;

    public GlossaryAdminService(GlossaryCatalog catalog, MongoTemplate mongo, Clock clock) {
        this.catalog = catalog;
        this.mongo = mongo;
        this.clock = clock;
    }

    public Terms list() {
        catalog.evict();
        Glossary served = catalog.glossary();
        Map<String, GlossaryTermEdit> edits = catalog.edits().stream()
                .collect(Collectors.toMap(GlossaryTermEdit::id, Function.identity()));
        List<AdminTerm> terms = served.entries().stream().map(e -> view(e, served.origin(e.id()), edits.get(e.id())))
                .toList();
        return new Terms(terms.size(), terms);
    }

    /** Ajout d'un terme (400 si invalide ou déjà présent). */
    public AdminTerm create(String userId, TermRequest request) {
        return write(userId, request, null);
    }

    /** Modification du terme {@code id} (livré ou ajouté ; 404 inconnu). */
    public AdminTerm update(String userId, String id, TermRequest request) {
        catalog.evict();
        catalog.glossary().find(id).filter(e -> e.id().equals(id)).orElseThrow(GlossaryTermNotFoundException::new);
        return write(userId, request, id);
    }

    /**
     * Retrait : terme ajouté => supprimé ; terme livré modifié => retour au fichier ; terme livré inchangé => 409
     * {@code GLOSSARY_SHIPPED_TERM} ; inconnu => 404. Renvoie le terme servi ensuite (null si retiré).
     */
    public AdminTerm remove(String id) {
        catalog.evict();
        Glossary served = catalog.glossary();
        served.find(id).filter(e -> e.id().equals(id)).orElseThrow(GlossaryTermNotFoundException::new);
        if (served.origin(id) == Glossary.Origin.FILE) {
            throw new GlossaryAdminException(409, ErrorCode.GLOSSARY_SHIPPED_TERM, FieldErrors.none());
        }
        mongo.remove(org.springframework.data.mongodb.core.query.Query.query(
                org.springframework.data.mongodb.core.query.Criteria.where("_id").is(id)), GlossaryTermEdit.class);
        catalog.evict();
        return catalog.glossary().entries().stream().filter(e -> e.id().equals(id)).findFirst()
                .map(e -> view(e, Glossary.Origin.FILE, null)).orElse(null);
    }

    private AdminTerm write(String userId, TermRequest request, String replacing) {
        Glossary.Entry candidate = candidate(request);
        catalog.evict();
        Map<String, Glossary.Problem> problems = catalog.glossary().problems(candidate, replacing);
        if (!problems.isEmpty()) {
            FieldErrors errors = new FieldErrors();
            problems.forEach((field, problem) -> put(errors, field, problem));
            throw new GlossaryAdminException(400, ErrorCode.GLOSSARY_INVALID_TERM, errors);
        }
        GlossaryTermEdit edit = new GlossaryTermEdit(candidate.id(), candidate.englishForms(), candidate.frenchForms(),
                candidate.definition().en(), candidate.definition().fr(), clock.instant(), userId);
        if (replacing == null) {
            mongo.insert(edit); // ajout simultané du même terme : clé en double => 409
        } else {
            mongo.save(edit);
        }
        catalog.evict();
        Glossary served = catalog.glossary();
        return view(edit.entry(), served.origin(edit.id()), edit);
    }

    /** Saisie nettoyée (espaces retirés, listes vides tolérées pour être refusées par la validation). */
    static Glossary.Entry candidate(TermRequest request) {
        List<String> english = clean(request == null ? null : request.englishForms());
        List<String> french = clean(request == null ? null : request.frenchForms());
        String en = request == null || request.definitionEn() == null ? null : request.definitionEn().strip();
        String fr = request == null || request.definitionFr() == null || request.definitionFr().isBlank() ? null
                : request.definitionFr().strip();
        String term = english.isEmpty() ? "" : english.get(0);
        return new Glossary.Entry(Glossary.slug(term), term, english, french.isEmpty() ? null : french.get(0),
                LocalizedText.of(en, fr), french);
    }

    private static List<String> clean(List<String> forms) {
        return forms == null ? List.of() : forms.stream().map(f -> f == null ? "" : f.strip().replaceAll("\\s+", " "))
                .toList();
    }

    private static void put(FieldErrors errors, String field, Glossary.Problem problem) {
        switch (problem) {
            case REQUIRED -> errors.put(field, ErrorCode.FIELD_REQUIRED);
            case INVALID -> errors.put(field, ErrorCode.FIELD_INVALID);
            case DUPLICATE -> errors.put(field, ErrorCode.GLOSSARY_FORMS_DUPLICATE);
            case TERM_EXISTS -> errors.put(field, ErrorCode.GLOSSARY_TERM_EXISTS);
            case RENAMED -> errors.put(field, ErrorCode.GLOSSARY_TERM_RENAMED);
            case FORM_USED -> errors.put(field, ErrorCode.GLOSSARY_FORM_USED);
            case TOO_LONG -> {
                if (field.startsWith("definition")) {
                    errors.put(field, ErrorCode.GLOSSARY_DEFINITION_TOO_LONG,
                            Map.of("max", Glossary.MAX_DEFINITION_LENGTH));
                } else {
                    errors.put(field, ErrorCode.GLOSSARY_FORMS_TOO_LONG,
                            Map.of("count", Glossary.MAX_FORMS, "max", Glossary.MAX_FORM_LENGTH));
                }
            }
            default -> throw new IllegalStateException(Objects.toString(problem));
        }
    }

    private static AdminTerm view(Glossary.Entry e, Glossary.Origin origin, GlossaryTermEdit edit) {
        return new AdminTerm(e.id(), e.term(), e.englishForms(), e.frenchForms(), e.definition().en(),
                e.definition().fr(), origin, origin != Glossary.Origin.ONLINE,
                edit == null ? null : edit.updatedAt(), edit == null ? null : edit.updatedBy());
    }
}
