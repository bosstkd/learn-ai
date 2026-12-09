package com.learnai.i18n;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Story #129 (pur) : règle des TERMES TECHNIQUES d'une leçon française. Chaque terme du glossaire
 * ({@code i18n/glossary-fr.txt}) est suivi du terme anglais entre parenthèses à sa PREMIÈRE occurrence dans le corps
 * de la leçon, « réseau de neurones (neural network) », et à elle seule. Corps = sections {@code ## } (le résumé de
 * leçon du préambule est un récapitulatif), hors titres, blocs de code et code en ligne ; espaces normalisés (une
 * parenthèse peut passer à la ligne). Correspondance insensible à la casse, pluriel régulier (s/x) accepté.
 *
 * <p>Story #139 : le glossaire n'est plus la seule source. {@link #lessonIssues} y ajoute automatiquement les termes
 * ANNOTÉS par le traducteur dans la leçon ({@code **terme français (english term)**}, le terme anglais figurant dans
 * la leçon anglaise : {@link #annotated}) ; la règle s'applique alors à ces termes DANS CETTE LEÇON (un mot courant
 * comme « pas » (stride) ne s'impose pas aux autres leçons). Le glossaire garde les termes communs à toutes les
 * leçons ; une ligne {@code !forme française = forme anglaise} exclut une annotation de la récolte. Une occurrence
 * comprise dans l'occurrence d'un terme plus long (« composantes principales » dans « analyse en composantes
 * principales ») ne compte pas.
 */
public final class TechnicalTerms {

    /** Terme : formes françaises, formes anglaises acceptées entre parenthèses. */
    public record Term(List<String> french, List<String> english) {
    }

    private final List<Term> terms;
    private final List<Term> excluded;

    private TechnicalTerms(List<Term> terms) {
        this(terms, List.of());
    }

    private TechnicalTerms(List<Term> terms, List<Term> excluded) {
        this.terms = List.copyOf(terms);
        this.excluded = List.copyOf(excluded);
    }

    /** Lignes {@code !…} : annotations à ne pas récolter (story #139). */
    public List<Term> excluded() {
        return excluded;
    }

    public List<Term> terms() {
        return terms;
    }

    /** Glossaire lu depuis son texte (lignes {@code fr|fr = en|en}, {@code #} = commentaire). */
    public static TechnicalTerms parse(String glossary) {
        List<Term> terms = new ArrayList<>();
        List<Term> excluded = new ArrayList<>();
        for (String raw : glossary.split("\n")) {
            String line = raw.strip();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            boolean exclusion = line.startsWith("!");
            if (exclusion) {
                line = line.substring(1).strip();
            }
            int eq = line.indexOf(" = ");
            if (eq < 0) {
                throw new IllegalArgumentException("Glossary line without \" = \": " + line);
            }
            List<String> fr = forms(line.substring(0, eq));
            List<String> en = forms(line.substring(eq + 3));
            if (fr.isEmpty() || en.isEmpty()) {
                throw new IllegalArgumentException("Glossary line without French or English term: " + line);
            }
            (exclusion ? excluded : terms).add(new Term(fr, en));
        }
        return new TechnicalTerms(terms, excluded);
    }

    private static List<String> forms(String part) {
        List<String> forms = new ArrayList<>();
        for (String f : part.split("\\|")) {
            if (!f.isBlank()) {
                forms.add(f.strip());
            }
        }
        return forms;
    }

    private static final Pattern ANNOTATION = Pattern.compile(
            "\\*\\*([^*()]+?)\\s+\\(([a-z][a-z0-9' -]*[a-z0-9])\\)\\*\\*");
    private static final Pattern LEADING_ARTICLE = Pattern.compile(
            "^(?:(?:le|la|les|un|une|des|du|de la|de l'|au|aux)\\s+|l'|d')");
    private static final int MAX_TERM_WORDS = 6;
    /** Annotation d'un seul mot plus courte = sigle (« (CT) ») : rappel, pas un terme traduit. */
    private static final int MIN_ENGLISH_LETTERS = 4;

    /**
     * Story #139 (pur) : termes annotés en gras par le traducteur, {@code **terme (english)**}, dont le terme anglais
     * figure (mots entiers, casse ignorée) dans le corps de la leçon anglaise {@code englishMarkdown}. Article initial
     * retiré du terme français ; un terme de plus de {@value #MAX_TERM_WORDS} mots, identique à l'anglais, ou un sigle
     * (un mot anglais de moins de {@value #MIN_ENGLISH_LETTERS} lettres) est ignoré.
     */
    public static List<Term> annotated(String frenchMarkdown, String englishMarkdown) {
        String english = body(englishMarkdown);
        Map<String, Term> found = new LinkedHashMap<>();
        Matcher m = ANNOTATION.matcher(body(frenchMarkdown));
        while (m.find()) {
            String fr = LEADING_ARTICLE.matcher(m.group(1).strip()).replaceFirst("").strip();
            String en = m.group(2).strip();
            if (fr.isEmpty() || !fr.matches(".*\\p{L}.*") || fr.equals(en) || fr.split("\\s+").length > MAX_TERM_WORDS
                    || (en.length() < MIN_ENGLISH_LETTERS && !en.contains(" "))
                    || !Pattern.compile("(?<![\\p{L}\\p{N}])" + Pattern.quote(en) + "(?![\\p{L}\\p{N}])")
                    .matcher(english).find()) {
                continue;
            }
            found.putIfAbsent(fr, new Term(List.of(fr), List.of(en)));
        }
        return List.copyOf(found.values());
    }

    /**
     * Glossaire complété par {@code extra} (story #139) : un terme dont une forme française ou anglaise est déjà
     * connue (glossaire ou exclusion) n'est pas ajouté.
     */
    public TechnicalTerms with(List<Term> extra) {
        Set<String> known = new HashSet<>();
        for (Term t : concat(terms, excluded)) {
            t.french().forEach(f -> known.add("fr:" + f.toLowerCase(Locale.ROOT)));
            t.english().forEach(e -> known.add("en:" + e.toLowerCase(Locale.ROOT)));
        }
        List<Term> all = new ArrayList<>(terms);
        for (Term t : extra) {
            boolean clash = t.french().stream().anyMatch(f -> known.contains("fr:" + f.toLowerCase(Locale.ROOT)))
                    || t.english().stream().anyMatch(e -> known.contains("en:" + e.toLowerCase(Locale.ROOT)));
            if (!clash) {
                all.add(t);
                t.french().forEach(f -> known.add("fr:" + f.toLowerCase(Locale.ROOT)));
                t.english().forEach(e -> known.add("en:" + e.toLowerCase(Locale.ROOT)));
            }
        }
        return new TechnicalTerms(all, excluded);
    }

    /**
     * Story #139 : écarts d'une leçon française pour le glossaire ET les termes annotés de cette leçon
     * ({@link #annotated} avec sa leçon anglaise {@code englishMarkdown}).
     */
    public List<String> lessonIssues(String courseId, String frenchMarkdown, String englishMarkdown) {
        return with(annotated(frenchMarkdown, englishMarkdown)).issues(courseId, frenchMarkdown);
    }

    private static List<Term> concat(List<Term> a, List<Term> b) {
        List<Term> all = new ArrayList<>(a);
        all.addAll(b);
        return all;
    }

    /** Écarts à la règle dans la leçon {@code markdown} (vide = conforme), chacun préfixé par {@code course:<id>}. */
    public List<String> issues(String courseId, String markdown) {
        String body = body(markdown);
        List<String> issues = new ArrayList<>();
        List<int[]> spans = spans(body);
        for (Term term : terms) {
            Matcher m = frenchPattern(term).matcher(body);
            boolean first = true;
            while (m.find()) {
                int start = m.start();
                int end = m.end();
                if (spans.stream().anyMatch(s -> s[0] <= start && end <= s[1] && s[1] - s[0] > end - start)) {
                    continue; // partie d'un terme plus long
                }
                boolean annotated = englishPattern(term).matcher(body.substring(m.end())).lookingAt();
                if (first && !annotated) {
                    issues.add("course:" + courseId + ": first \"" + m.group() + "\" must be followed by ("
                            + term.english().get(0) + ")");
                } else if (!first && annotated) {
                    issues.add("course:" + courseId + ": \"" + m.group() + "\" repeats the English term after its "
                            + "first occurrence");
                }
                first = false;
            }
        }
        return issues;
    }

    /** Occurrences de toutes les formes françaises (pour ignorer un terme inclus dans un terme plus long). */
    private List<int[]> spans(String body) {
        List<int[]> spans = new ArrayList<>();
        for (Term term : terms) {
            Matcher m = frenchPattern(term).matcher(body);
            while (m.find()) {
                spans.add(new int[] {m.start(), m.end()});
            }
        }
        return spans;
    }

    private static Pattern frenchPattern(Term term) {
        return Pattern.compile(term.french().stream()
                        .map(f -> "(?<![\\p{L}\\p{N}-])" + Pattern.quote(f) + "[sx]?(?![\\p{L}\\p{N}])")
                        .reduce((a, b) -> a + "|" + b).orElseThrow(),
                Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    }

    private static Pattern englishPattern(Term term) {
        return Pattern.compile("(?:\\*\\*)?\\s*\\((?:" + term.english().stream().map(e -> Pattern.quote(e) + "s?")
                        .reduce((a, b) -> a + "|" + b).orElseThrow() + ")\\)",
                Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    }

    /** Corps de la leçon : sections, sans titres ni code, espaces normalisés (pur). */
    static String body(String markdown) {
        StringBuilder text = new StringBuilder();
        boolean inSections = false;
        String fence = null;
        for (String line : markdown.replace("\r\n", "\n").split("\n", -1)) {
            String trimmed = line.strip();
            if (fence != null) {
                if (trimmed.startsWith(fence) && trimmed.replace(fence.substring(0, 1), "").isEmpty()) {
                    fence = null;
                }
                continue;
            }
            if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
                fence = trimmed.substring(0, 3);
                continue;
            }
            if (line.startsWith("## ")) {
                inSections = true;
                continue;
            }
            if (!inSections || trimmed.startsWith("#")) {
                continue;
            }
            text.append(trimmed.replaceAll("`[^`]*`", " 0 ")).append(' ');
        }
        return text.toString().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }
}
