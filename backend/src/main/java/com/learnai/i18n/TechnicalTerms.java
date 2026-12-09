package com.learnai.i18n;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Story #129 (pur) : règle des TERMES TECHNIQUES d'une leçon française. Chaque terme du glossaire
 * ({@code i18n/glossary-fr.txt}) est suivi du terme anglais entre parenthèses à sa PREMIÈRE occurrence dans le corps
 * de la leçon, « réseau de neurones (neural network) », et à elle seule. Corps = sections {@code ## } (le résumé de
 * leçon du préambule est un récapitulatif), hors titres, blocs de code et code en ligne ; espaces normalisés (une
 * parenthèse peut passer à la ligne). Correspondance insensible à la casse, pluriel régulier (s/x) accepté.
 */
public final class TechnicalTerms {

    /** Terme : formes françaises, formes anglaises acceptées entre parenthèses. */
    public record Term(List<String> french, List<String> english) {
    }

    private final List<Term> terms;

    private TechnicalTerms(List<Term> terms) {
        this.terms = List.copyOf(terms);
    }

    public List<Term> terms() {
        return terms;
    }

    /** Glossaire lu depuis son texte (lignes {@code fr|fr = en|en}, {@code #} = commentaire). */
    public static TechnicalTerms parse(String glossary) {
        List<Term> terms = new ArrayList<>();
        for (String raw : glossary.split("\n")) {
            String line = raw.strip();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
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
            terms.add(new Term(fr, en));
        }
        return new TechnicalTerms(terms);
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

    /** Écarts à la règle dans la leçon {@code markdown} (vide = conforme), chacun préfixé par {@code course:<id>}. */
    public List<String> issues(String courseId, String markdown) {
        String body = body(markdown);
        List<String> issues = new ArrayList<>();
        for (Term term : terms) {
            Matcher m = frenchPattern(term).matcher(body);
            boolean first = true;
            while (m.find()) {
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

    private static Pattern frenchPattern(Term term) {
        return Pattern.compile(term.french().stream()
                        .map(f -> "(?<![\\p{L}\\p{N}-])" + Pattern.quote(f) + "[sx]?(?![\\p{L}\\p{N}])")
                        .reduce((a, b) -> a + "|" + b).orElseThrow(),
                Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    }

    private static Pattern englishPattern(Term term) {
        return Pattern.compile("\\s*\\((?:" + term.english().stream().map(e -> Pattern.quote(e) + "s?")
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
