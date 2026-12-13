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

    /**
     * Story #148 : points relus pour une saisie en ligne (mêmes noms que {@code GLOSSARY_CHECKLIST} de
     * {@code scripts/translation-review.py}, unité {@code glossary:definitions}).
     */
    public static final List<String> CHECKLIST = List.of("french", "meaning", "technical-terms", "english");

    /**
     * Terme vu par l'administration. Story #148 : {@code languageIssues} = problèmes d'anglais (story #47 : et de
     * simplicité B1) de la définition (saisie antérieure au contrôle) ; relecture des saisies en ligne : {@code fingerprint} (null = terme livré
     * inchangé, relu dans le registre des fichiers), {@code reviewedBy/reviewedAt} (relecture À JOUR seulement),
     * {@code reviewPending} ; {@code served} = faux si la saisie attend sa relecture alors qu'elle est exigée.
     */
    public record AdminTerm(String id, String term, List<String> englishForms, List<String> frenchForms,
                            String definitionEn, String definitionFr, Glossary.Origin origin, boolean shipped,
                            Instant updatedAt, String updatedBy, List<String> languageIssues, String fingerprint,
                            String reviewedBy, Instant reviewedAt, boolean reviewPending, boolean served) {
    }

    /**
     * Liste complète (ordre alphabétique). Story #148 : {@code pendingReviews} = saisies en ligne sans relecture à
     * jour, {@code reviewRequired} = {@code CONTENT_REQUIRE_HUMAN_REVIEW}, {@code checklist} = points à cocher.
     */
    public record Terms(int total, List<AdminTerm> terms, int pendingReviews, boolean reviewRequired,
                        List<String> checklist) {
    }

    /** Story #148 : relecture de la saisie actuelle ({@code fingerprint} = empreinte lue, tous les points cochés). */
    public record ReviewRequest(String fingerprint, List<String> checked) {
    }

    /** Saisie : 1re forme anglaise = terme (identifiant), 1re forme française = équivalent affiché. */
    public record TermRequest(List<String> englishForms, List<String> frenchForms, String definitionEn,
                              String definitionFr) {
    }

    private final GlossaryCatalog catalog;
    private final MongoTemplate mongo;
    private final Clock clock;
    private final DefinitionLanguage language;

    /** Sans contrôle d'anglais (tests). */
    public GlossaryAdminService(GlossaryCatalog catalog, MongoTemplate mongo, Clock clock) {
        this(catalog, mongo, clock, DefinitionLanguage.NONE);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public GlossaryAdminService(GlossaryCatalog catalog, MongoTemplate mongo, Clock clock,
                                DefinitionLanguage language) {
        this.catalog = catalog;
        this.mongo = mongo;
        this.clock = clock;
        this.language = language;
    }

    public Terms list() {
        catalog.evict();
        Glossary all = catalog.withAllEdits();
        Glossary served = catalog.glossary();
        Map<String, GlossaryTermEdit> edits = edits();
        Map<String, GlossaryTermReview> reviews = catalog.reviews();
        List<AdminTerm> terms = all.entries().stream()
                .map(e -> view(e, all.origin(e.id()), edits.get(e.id()), reviews.get(e.id()), served)).toList();
        int pending = (int) terms.stream().filter(AdminTerm::reviewPending).count();
        return new Terms(terms.size(), terms, pending, catalog.requireReview(), CHECKLIST);
    }

    /**
     * Story #148 : relecture HUMAINE de la saisie en ligne {@code id} : 404 inconnu, 409 {@code
     * GLOSSARY_REVIEW_SHIPPED_TERM} (terme livré inchangé : registre des fichiers), 409 {@code GLOSSARY_REVIEW_STALE}
     * (saisie modifiée depuis), 400 {@code GLOSSARY_REVIEW_INCOMPLETE} (un point non coché).
     */
    public AdminTerm review(String reviewer, String id, ReviewRequest request) {
        catalog.evict();
        Glossary all = catalog.withAllEdits();
        all.find(id).filter(e -> e.id().equals(id)).orElseThrow(GlossaryTermNotFoundException::new);
        GlossaryTermEdit edit = edits().get(id);
        if (edit == null) {
            throw new GlossaryAdminException(409, ErrorCode.GLOSSARY_REVIEW_SHIPPED_TERM, FieldErrors.none());
        }
        if (request == null || !edit.fingerprint().equals(request.fingerprint())) {
            throw new GlossaryAdminException(409, ErrorCode.GLOSSARY_REVIEW_STALE, FieldErrors.none());
        }
        List<String> checked = request.checked() == null ? List.of() : request.checked();
        if (!checked.containsAll(CHECKLIST)) {
            FieldErrors errors = new FieldErrors();
            errors.put("checked", ErrorCode.GLOSSARY_REVIEW_INCOMPLETE);
            throw new GlossaryAdminException(400, ErrorCode.GLOSSARY_REVIEW_INCOMPLETE, errors);
        }
        GlossaryTermReview review = new GlossaryTermReview(id, edit.fingerprint(), reviewer, clock.instant(),
                CHECKLIST);
        mongo.save(review);
        catalog.evict();
        return view(edit.entry(), all.origin(id), edit, review, catalog.glossary());
    }

    private Map<String, GlossaryTermEdit> edits() {
        return catalog.edits().stream().collect(Collectors.toMap(GlossaryTermEdit::id, Function.identity()));
    }

    /** Ajout d'un terme (400 si invalide ou déjà présent). */
    public AdminTerm create(String userId, TermRequest request) {
        return write(userId, request, null);
    }

    /** Modification du terme {@code id} (livré ou ajouté ; 404 inconnu). */
    public AdminTerm update(String userId, String id, TermRequest request) {
        catalog.evict();
        catalog.withAllEdits().find(id).filter(e -> e.id().equals(id)).orElseThrow(GlossaryTermNotFoundException::new);
        return write(userId, request, id);
    }

    /**
     * Retrait : terme ajouté => supprimé ; terme livré modifié => retour au fichier ; terme livré inchangé => 409
     * {@code GLOSSARY_SHIPPED_TERM} ; inconnu => 404. Renvoie le terme servi ensuite (null si retiré).
     */
    public AdminTerm remove(String id) {
        catalog.evict();
        Glossary all = catalog.withAllEdits();
        all.find(id).filter(e -> e.id().equals(id)).orElseThrow(GlossaryTermNotFoundException::new);
        if (all.origin(id) == Glossary.Origin.FILE) {
            throw new GlossaryAdminException(409, ErrorCode.GLOSSARY_SHIPPED_TERM, FieldErrors.none());
        }
        org.springframework.data.mongodb.core.query.Query byId = org.springframework.data.mongodb.core.query.Query
                .query(org.springframework.data.mongodb.core.query.Criteria.where("_id").is(id));
        mongo.remove(byId, GlossaryTermEdit.class);
        mongo.remove(byId, GlossaryTermReview.class); // story #148 : relecture d'une saisie disparue
        catalog.evict();
        Glossary served = catalog.glossary();
        return served.entries().stream().filter(e -> e.id().equals(id)).findFirst()
                .map(e -> view(e, Glossary.Origin.FILE, null, null, served)).orElse(null);
    }

    private AdminTerm write(String userId, TermRequest request, String replacing) {
        Glossary.Entry candidate = candidate(request);
        catalog.evict();
        Map<String, Glossary.Problem> problems = catalog.withAllEdits().problems(candidate, replacing);
        List<String> english = problems.containsKey("definitionEn") ? List.of()
                : language.issues(candidate.term(), candidate.definition().en());
        List<String> plain = problems.containsKey("definitionEn") || !english.isEmpty() ? List.of()
                : plainIssues(candidate, catalog.withAllEdits());
        if (!problems.isEmpty() || !english.isEmpty() || !plain.isEmpty()) {
            FieldErrors errors = new FieldErrors();
            problems.forEach((field, problem) -> put(errors, field, problem));
            if (!english.isEmpty()) { // story #148 : même contrôle d'anglais que les définitions livrées
                errors.put("definitionEn", ErrorCode.GLOSSARY_DEFINITION_NOT_ENGLISH,
                        Map.of("detail", String.join("; ", english)));
            }
            if (!plain.isEmpty()) { // story #47 : anglais simple (niveau B1), comme les définitions livrées
                errors.put("definitionEn", ErrorCode.GLOSSARY_DEFINITION_NOT_PLAIN,
                        Map.of("detail", String.join("; ", plain)));
            }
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
        return view(edit.entry(), catalog.withAllEdits().origin(edit.id()), edit, catalog.reviews().get(edit.id()),
                catalog.glossary());
    }

    /** Story #47 : problèmes de simplicité (B1) d'une définition ; termes du glossaire et formes du terme = connus. */
    static List<String> plainIssues(Glossary.Entry entry, Glossary glossary) {
        List<String> known = new java.util.ArrayList<>(PlainEnglish.formsOf(glossary));
        known.addAll(entry.englishForms());
        return PlainEnglish.issues(entry.definition().en(), known);
    }

    private List<String> languageIssues(Glossary.Entry e, Glossary served) {
        List<String> issues = new java.util.ArrayList<>(language.issues(e.term(), e.definition().en()));
        issues.addAll(plainIssues(e, served));
        return issues;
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

    private AdminTerm view(Glossary.Entry e, Glossary.Origin origin, GlossaryTermEdit edit,
                           GlossaryTermReview review, Glossary served) {
        boolean online = edit != null && origin != Glossary.Origin.FILE;
        GlossaryTermReview current = online && review != null && review.covers(edit) ? review : null;
        boolean isServed = served.find(e.id()).filter(s -> s.id().equals(e.id())).map(s -> s.equals(e)).orElse(false);
        return new AdminTerm(e.id(), e.term(), e.englishForms(), e.frenchForms(), e.definition().en(),
                e.definition().fr(), origin, origin != Glossary.Origin.ONLINE,
                edit == null ? null : edit.updatedAt(), edit == null ? null : edit.updatedBy(),
                online ? languageIssues(e, served) : List.of(),
                online ? edit.fingerprint() : null, current == null ? null : current.reviewer(),
                current == null ? null : current.reviewedAt(), online && current == null, isServed);
    }
}
