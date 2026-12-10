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

    /** Entrée : {@code id} = slug du terme anglais, formes anglaises, terme français, définition {en, fr}. */
    public record Entry(String id, String term, List<String> englishForms, String frenchTerm,
                        LocalizedText definition) {
    }

    /** Nombre maximal d'entrées renvoyées par une recherche. */
    public static final int MAX_RESULTS = 50;

    private final List<Entry> entries;

    private Glossary(List<Entry> entries) {
        this.entries = List.copyOf(entries);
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
            entries.add(new Entry(id, term, List.copyOf(t.english()), t.french().get(0), d.definition()));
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
        StringBuilder prose = new StringBuilder();
        for (String text : texts == null ? List.<String>of() : texts) {
            if (text != null) {
                prose.append(withoutCode(text)).append('\n');
            }
        }
        String folded = " " + normalize(prose.toString().replaceAll("[^\\p{L}\\p{N}\\s'-]", " ")) + " ";
        return entries.stream().filter(e -> e.englishForms().stream().anyMatch(f -> mentions(folded, normalize(f))))
                .toList();
    }

    private static boolean mentions(String folded, String form) {
        if (form.isEmpty()) {
            return false;
        }
        for (String candidate : List.of(form, form + "s", form + "es")) {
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
