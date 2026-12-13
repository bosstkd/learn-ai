package com.learnai.glossary;

import com.learnai.i18n.LocalizedText;
import com.learnai.i18n.TechnicalTerms;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Story #140 (pur) : GLOSSAIRE des termes techniques. Les ÉQUIVALENCES viennent de {@code i18n/glossary-fr.txt}
 * (source unique, aussi lue par {@link TechnicalTerms} pour les leçons françaises) ; les DÉFINITIONS bilingues de
 * {@code glossary/definitions.json} ({@code {terms: [{term, definition: {en, fr}}]}}, {@code term} = PREMIÈRE forme
 * anglaise d'une ligne du glossaire). Validé à la construction : chaque terme du glossaire (hors exclusions
 * {@code !}) a exactement une définition, chaque définition un terme du glossaire, anglais non vide. Recherche par
 * terme ANGLAIS (casse, accents et espaces ignorés, pluriel régulier accepté) : exact, puis début, puis contenu.
 */
public final class Glossary {

    /** Définition lue du fichier. */
    public record Definition(String term, LocalizedText definition) {
    }

    /**
     * Entrée : {@code id} = slug du terme anglais, formes anglaises, terme français, définition {en, fr} ;
     * story #145 : {@code frenchForms} = formes françaises (la 1re = {@code frenchTerm}), surlignées dans les leçons
     * servies en français.
     */
    public record Entry(String id, String term, List<String> englishForms, String frenchTerm,
                        LocalizedText definition, List<String> frenchForms) {

        public Entry {
            englishForms = List.copyOf(englishForms);
            frenchForms = frenchForms == null || frenchForms.isEmpty()
                    ? (frenchTerm == null ? List.of() : List.of(frenchTerm)) : List.copyOf(frenchForms);
        }

        /** Constructeur d'avant la story #145 : seule forme française = {@code frenchTerm}. */
        public Entry(String id, String term, List<String> englishForms, String frenchTerm, LocalizedText definition) {
            this(id, term, englishForms, frenchTerm, definition, null);
        }

        /** Story #145 : entrée saisie en ligne (1re forme anglaise = terme, 1re forme française = équivalent). */
        public static Entry of(List<String> englishForms, List<String> frenchForms, LocalizedText definition) {
            return new Entry(slug(englishForms.get(0)), englishForms.get(0), englishForms, frenchForms.get(0),
                    definition, frenchForms);
        }
    }

    /** Story #145 : provenance d'une entrée servie. */
    public enum Origin {
        /** Fichiers livrés, inchangée. */
        FILE,
        /** Terme livré modifié en ligne (la base fait foi). */
        EDITED,
        /** Terme ajouté en ligne. */
        ONLINE
    }

    /** Story #145 : longueurs maximales d'une saisie en ligne. */
    public static final int MAX_FORM_LENGTH = 80;
    public static final int MAX_FORMS = 6;
    public static final int MAX_DEFINITION_LENGTH = 600;

    /** Nombre maximal d'entrées renvoyées par une recherche. */
    public static final int MAX_RESULTS = 50;

    private final List<Entry> entries;
    private final Map<String, Origin> origins;

    private Glossary(List<Entry> entries) {
        this(entries, Map.of());
    }

    private Glossary(List<Entry> entries, Map<String, Origin> origins) {
        this.entries = List.copyOf(entries);
        this.origins = Map.copyOf(origins);
    }

    public static Glossary of(TechnicalTerms terms, List<Definition> definitions) {
        Map<String, Definition> byTerm = new LinkedHashMap<>();
        for (Definition d : definitions) {
            if (d.term() == null || d.term().isBlank()) {
                throw new IllegalArgumentException("Glossary definition without term");
            }
            if (d.definition() == null || d.definition().en() == null || d.definition().en().isBlank()) {
                throw new IllegalArgumentException("Glossary term without English definition: " + d.term());
            }
            if (byTerm.put(normalize(d.term()), d) != null) {
                throw new IllegalArgumentException("Glossary term defined twice: " + d.term());
            }
        }
        List<Entry> entries = new ArrayList<>();
        Map<String, String> ids = new HashMap<>();
        for (TechnicalTerms.Term t : terms.terms()) {
            String term = t.english().get(0);
            Definition d = byTerm.remove(normalize(term));
            if (d == null) {
                throw new IllegalArgumentException("Glossary term without definition: " + term);
            }
            String id = slug(term);
            if (ids.put(id, term) != null) {
                throw new IllegalArgumentException("Glossary term listed twice: " + term);
            }
            entries.add(new Entry(id, term, List.copyOf(t.english()), t.french().get(0), d.definition(),
                    List.copyOf(t.french())));
        }
        if (!byTerm.isEmpty()) {
            throw new IllegalArgumentException("Glossary definitions without a glossary term: "
                    + byTerm.values().stream().map(Definition::term).toList());
        }
        entries.sort(Comparator.comparing(e -> normalize(e.term())));
        return new Glossary(entries);
    }

    public List<Entry> entries() {
        return entries;
    }

    /** Story #145 : provenance de l'entrée {@code id} (FILE si inconnue). */
    public Origin origin(String id) {
        return origins.getOrDefault(id, Origin.FILE);
    }

    /**
     * Story #145 (pur) : glossaire SERVI = celui-ci (fichiers) + termes saisis en ligne : une entrée en ligne de même
     * id REMPLACE l'entrée livrée (EDITED), les autres s'ajoutent (ONLINE) ; ordre alphabétique. Une entrée en ligne
     * devenue invalide (forme anglaise reprise depuis par un fichier livré) est ignorée : jamais de démarrage refusé à
     * cause de la base.
     */
    public Glossary withOnline(List<Entry> online) {
        Map<String, Entry> byId = new LinkedHashMap<>();
        Map<String, Origin> origin = new HashMap<>();
        entries.forEach(e -> byId.put(e.id(), e));
        for (Entry e : online == null ? List.<Entry>of() : online) {
            boolean shipped = byId.containsKey(e.id()) && origin.get(e.id()) == null;
            Glossary current = new Glossary(new ArrayList<>(byId.values()));
            if (!current.problems(e, byId.containsKey(e.id()) ? e.id() : null).isEmpty()) {
                continue;
            }
            byId.put(e.id(), e);
            origin.put(e.id(), shipped ? Origin.EDITED : Origin.ONLINE);
        }
        List<Entry> merged = new ArrayList<>(byId.values());
        merged.sort(Comparator.comparing(e -> normalize(e.term())));
        return new Glossary(merged, origin);
    }

    /**
     * Story #145 (pur) : problèmes d'une saisie en ligne, par champ ({@code englishForms}, {@code frenchForms},
     * {@code definitionEn}, {@code definitionFr}) ; {@code replacing} = id de l'entrée remplacée (null = ajout).
     * Règles : 1 à {@value #MAX_FORMS} formes non vides de {@value #MAX_FORM_LENGTH} caractères au plus dans
     * chaque langue, sans doublon ; définition anglaise obligatoire, {@value #MAX_DEFINITION_LENGTH} caractères au
     * plus (française facultative) ; aucune forme anglaise déjà employée par un AUTRE terme ; un terme ajouté ne
     * reprend pas l'id d'un terme existant ; un terme modifié garde sa 1re forme anglaise (son id).
     */
    public Map<String, Problem> problems(Entry candidate, String replacing) {
        Map<String, Problem> out = new LinkedHashMap<>();
        formsProblem(candidate.englishForms()).ifPresent(p -> out.put("englishForms", p));
        formsProblem(candidate.frenchForms()).ifPresent(p -> out.put("frenchForms", p));
        String en = candidate.definition() == null ? null : candidate.definition().en();
        String fr = candidate.definition() == null ? null : candidate.definition().fr();
        if (en == null || en.isBlank()) {
            out.put("definitionEn", Problem.REQUIRED);
        } else if (en.length() > MAX_DEFINITION_LENGTH) {
            out.put("definitionEn", Problem.TOO_LONG);
        }
        if (fr != null && fr.length() > MAX_DEFINITION_LENGTH) {
            out.put("definitionFr", Problem.TOO_LONG);
        }
        if (out.containsKey("englishForms")) {
            return out;
        }
        if (candidate.id().isEmpty()) {
            out.put("englishForms", Problem.INVALID);
        } else if (replacing == null && entries.stream().anyMatch(e -> e.id().equals(candidate.id()))) {
            out.put("englishForms", Problem.TERM_EXISTS);
        } else if (replacing != null && !replacing.equals(candidate.id())) {
            out.put("englishForms", Problem.RENAMED);
        } else {
            for (Entry other : entries) {
                if (!other.id().equals(candidate.id()) && other.englishForms().stream().anyMatch(f ->
                        candidate.englishForms().stream().anyMatch(c -> sameTerm(normalize(f), normalize(c))
                                || sameTerm(normalize(c), normalize(f))))) {
                    out.put("englishForms", Problem.FORM_USED);
                    break;
                }
            }
        }
        return out;
    }

    /** Story #145 : motif de refus d'un champ (traduit en code d'erreur par l'administration). */
    public enum Problem { REQUIRED, TOO_LONG, INVALID, DUPLICATE, TERM_EXISTS, RENAMED, FORM_USED }

    private static Optional<Problem> formsProblem(List<String> forms) {
        if (forms == null || forms.isEmpty() || forms.stream().anyMatch(f -> f == null || f.isBlank())) {
            return Optional.of(Problem.REQUIRED);
        }
        if (forms.size() > MAX_FORMS || forms.stream().anyMatch(f -> f.length() > MAX_FORM_LENGTH)) {
            return Optional.of(Problem.TOO_LONG);
        }
        if (forms.stream().map(Glossary::normalize).distinct().count() < forms.size()) {
            return Optional.of(Problem.DUPLICATE);
        }
        return Optional.empty();
    }

    /** Entrée dont une forme anglaise est exactement {@code term} (au pluriel régulier près), ou son id. */
    public Optional<Entry> find(String term) {
        String q = normalize(term);
        if (q.isEmpty()) {
            return Optional.empty();
        }
        return entries.stream().filter(e -> e.id().equals(q) || e.englishForms().stream()
                .anyMatch(f -> sameTerm(normalize(f), q))).findFirst();
    }

    /**
     * Recherche par terme anglais, au plus {@link #MAX_RESULTS} résultats ; vide = TOUT le glossaire (ordre
     * alphabétique, sans limite : liste de l'écran Glossaire, story #142 ; le glossaire est borné par son fichier).
     */
    public List<Entry> search(String query) {
        String q = normalize(query);
        if (q.isEmpty()) {
            return entries;
        }
        List<Entry> found = new ArrayList<>();
        for (int rank = 0; rank < 3; rank++) {
            for (Entry e : entries) {
                if (!found.contains(e) && rankOf(e, q) == rank) {
                    found.add(e);
                }
            }
        }
        return found.stream().limit(MAX_RESULTS).toList();
    }

    private static int rankOf(Entry e, String q) {
        int best = Integer.MAX_VALUE;
        for (String form : e.englishForms()) {
            String f = normalize(form);
            if (sameTerm(f, q)) {
                best = Math.min(best, 0);
            } else if (f.startsWith(q)) {
                best = Math.min(best, 1);
            } else if (f.contains(q) || f.contains(singular(q))) {
                best = Math.min(best, 2);
            }
        }
        return best;
    }

    private static boolean sameTerm(String form, String q) {
        return form.equals(q) || form.equals(singular(q));
    }

    private static String singular(String q) {
        if (q.endsWith("es") && q.length() > 4 && (q.endsWith("xes") || q.endsWith("ses"))) {
            return q.substring(0, q.length() - 2);
        }
        return q.endsWith("s") && q.length() > 3 ? q.substring(0, q.length() - 1) : q;
    }

    /**
     * Story #60 : entrées du glossaire dont une forme anglaise (au pluriel régulier près, mot entier, casse ignorée)
     * figure dans le TEXTE PROSE de {@code texts} (blocs de code délimités ``` et code en ligne `…` ignorés), dans
     * l'ordre alphabétique du glossaire : termes à mettre en évidence dans un cours.
     */
    public List<Entry> termsIn(java.util.Collection<String> texts) {
        return termsIn(texts, false);
    }

    /**
     * Story #145 : idem ; {@code french} (leçon servie en français) => les formes FRANÇAISES comptent aussi (le
     * terme français de la leçon est surligné, pas seulement l'annotation anglaise entre parenthèses).
     */
    public List<Entry> termsIn(java.util.Collection<String> texts, boolean french) {
        StringBuilder prose = new StringBuilder();
        for (String text : texts == null ? List.<String>of() : texts) {
            if (text != null) {
                prose.append(withoutCode(text)).append('\n');
            }
        }
        String folded = " " + normalize(prose.toString().replace('\u2019', '\'').replaceAll("[^\\p{L}\\p{N}\\s'-]", " ")) + " ";
        return entries.stream().filter(e -> e.englishForms().stream().anyMatch(f -> mentions(folded, normalize(f)))
                || french && e.frenchForms().stream().anyMatch(f -> mentions(folded, normalize(f)))).toList();
    }

    private static boolean mentions(String folded, String form) {
        if (form.isEmpty()) {
            return false;
        }
        for (String candidate : List.of(form, form + "s", form + "es", form + "x")) {
            if (java.util.regex.Pattern.compile("(?<![\\p{L}\\p{N}])" + java.util.regex.Pattern.quote(candidate)
                    + "(?![\\p{L}\\p{N}])").matcher(folded).find()) {
                return true;
            }
        }
        return false;
    }

    /** Texte sans blocs de code délimités ni code en ligne. */
    static String withoutCode(String markdown) {
        return markdown.replaceAll("(?ms)^\\s*(```|~~~).*?^\\s*\\1\\s*$", " ").replaceAll("`[^`\\n]*`", " ");
    }

    /** Minuscules, accents retirés, tirets et espaces multiples ramenés à une espace. */
    static String normalize(String text) {
        if (text == null) {
            return "";
        }
        String n = Normalizer.normalize(text, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return n.toLowerCase(Locale.ROOT).replaceAll("[\\s_-]+", " ").strip();
    }

    /** Identifiant d'un terme (aussi jeton {@code definition:<id>} de la fiche de relecture, story #142). */
    public static String slug(String term) {
        return normalize(term).replaceAll("[^a-z0-9]+", "-").replaceAll("(^-|-$)", "");
    }
}
