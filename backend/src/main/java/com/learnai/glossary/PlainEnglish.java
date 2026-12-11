package com.learnai.glossary;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Story #47 (pur) : une définition du glossaire reste en ANGLAIS SIMPLE (niveau B1 du CECRL), lisible d'un coup
 * d'œil dans l'infobulle. Contrôle APPROCHÉ (l'humain tranche à la relecture) :
 * <ul>
 *   <li>au plus {@link #MAX_SENTENCES} phrases, {@link #MAX_SENTENCE_WORDS} mots par phrase, {@link #MAX_WORDS}
 *   mots en tout ;</li>
 *   <li>au plus {@link #MAX_DIFFICULT_WORDS} mots « difficiles » : >= {@link #DIFFICULT_SYLLABLES} syllabes
 *   (estimation), hors termes du glossaire (un terme défini ailleurs est une aide, pas un obstacle) et hors mots
 *   longs courants du niveau B1 ({@link #COMMON_LONG_WORDS}) ;</li>
 *   <li>aucun mot de registre soutenu ({@link #FORMAL_WORDS} : « thereby », « whereby »…), aucune abréviation
 *   latine (« i.e. », « e.g. », « etc. »), ni code ni formule ({@code `}, {@code $}).</li>
 * </ul>
 * Appliqué aux définitions livrées ({@code GlossaryTest}) et aux saisies en ligne ({@code GlossaryAdminService} :
 * 400 {@code GLOSSARY_DEFINITION_NOT_PLAIN}).
 */
public final class PlainEnglish {

    public static final int MAX_SENTENCES = 2;
    public static final int MAX_SENTENCE_WORDS = 25;
    public static final int MAX_WORDS = 30;
    public static final int MAX_DIFFICULT_WORDS = 2;
    public static final int DIFFICULT_SYLLABLES = 4;

    /** Mots longs mais courants au niveau B1 (listes de vocabulaire B1 usuelles). */
    public static final Set<String> COMMON_LONG_WORDS = Set.of(
            "everything", "everybody", "everyone", "information", "application", "automatically", "usually",
            "especially", "actually", "particular", "particularly", "necessary", "temperature", "vocabulary",
            "category", "community", "comfortable", "interesting", "experience", "available", "conversation",
            "communication", "international", "organisation", "organization", "situation", "education",
            "probably", "immediately", "definitely", "unfortunately", "individual", "repeatedly", "typically",
            "generally", "difference", "different", "material", "activity", "ability", "possibility",
            "description", "already", "electricity", "calculator", "television", "ordinary", "secretary");

    /** Mots de registre soutenu (C1+), à remplacer par un mot simple. */
    public static final Set<String> FORMAL_WORDS = Set.of(
            "thereby", "whereby", "wherein", "therein", "thereof", "hence", "thus", "henceforth", "heretofore",
            "notwithstanding", "aforementioned", "albeit", "insofar", "utilise", "utilize", "utilisation",
            "utilization", "commence", "facilitate", "ascertain", "subsequently", "endeavour", "endeavor",
            "pertaining", "whilst", "amongst", "viz", "vis-a-vis", "inasmuch", "nevertheless", "furthermore",
            "moreover", "consequently", "aforesaid", "hitherto", "thereafter");

    private static final Pattern WORD = Pattern.compile("[A-Za-z][A-Za-z'-]*");
    private static final Pattern SENTENCE_END = Pattern.compile("[.!?](?=\\s|$)");
    private static final Pattern LATIN = Pattern.compile("(?i)\\b(i\\.e\\.|e\\.g\\.|etc\\.|cf\\.)");
    private static final Pattern VOWELS = Pattern.compile("[aeiouy]+");

    private PlainEnglish() {
    }

    /** Problèmes (anglais, lisibles par l'admin) ; vide = définition simple. {@code knownTerms} = formes du glossaire. */
    public static List<String> issues(String definition, Collection<String> knownTerms) {
        List<String> issues = new ArrayList<>();
        if (definition == null || definition.isBlank()) {
            return issues;
        }
        Set<String> known = knownWords(knownTerms);
        List<String> sentences = sentences(definition);
        if (sentences.size() > MAX_SENTENCES) {
            issues.add(sentences.size() + " sentences (at most " + MAX_SENTENCES + ")");
        }
        int total = 0;
        for (String sentence : sentences) {
            int words = words(sentence).size();
            total += words;
            if (words > MAX_SENTENCE_WORDS) {
                issues.add("a sentence of " + words + " words (at most " + MAX_SENTENCE_WORDS + ")");
            }
        }
        if (total > MAX_WORDS) {
            issues.add(total + " words (at most " + MAX_WORDS + ")");
        }
        List<String> difficult = difficultWords(definition, known);
        if (difficult.size() > MAX_DIFFICULT_WORDS) {
            issues.add("too many long words: " + String.join(", ", difficult) + " (at most " + MAX_DIFFICULT_WORDS + ")");
        }
        List<String> formal = words(definition).stream().map(w -> w.toLowerCase(Locale.ROOT))
                .filter(FORMAL_WORDS::contains).distinct().toList();
        if (!formal.isEmpty()) {
            issues.add("formal words: " + String.join(", ", formal) + " (use simpler words)");
        }
        Matcher latin = LATIN.matcher(definition);
        if (latin.find()) {
            issues.add("abbreviation \"" + latin.group(1) + "\" (write it out)");
        }
        if (definition.contains("`") || definition.contains("$")) {
            issues.add("code or formula (keep the definition in words)");
        }
        return issues;
    }

    /** Mots difficiles (dans l'ordre, sans doublon) : longs, ni termes du glossaire, ni courants au niveau B1. */
    public static List<String> difficultWords(String definition, Collection<String> knownTerms) {
        return difficultWords(definition, knownWords(knownTerms));
    }

    private static List<String> difficultWords(String definition, Set<String> known) {
        return words(definition).stream().map(w -> w.toLowerCase(Locale.ROOT)).distinct()
                .filter(w -> syllables(w) >= DIFFICULT_SYLLABLES)
                .filter(w -> !COMMON_LONG_WORDS.contains(w) && !COMMON_LONG_WORDS.contains(singular(w)))
                .filter(w -> !known.contains(w) && !known.contains(singular(w)))
                .toList();
    }

    /** Estimation des syllabes : groupes de voyelles, « e » final muet retiré (sauf « -le »), au moins 1. */
    public static int syllables(String word) {
        String w = word.toLowerCase(Locale.ROOT).replaceAll("[^a-z]", "");
        if (w.isEmpty()) {
            return 0;
        }
        int count = 0;
        Matcher m = VOWELS.matcher(w);
        while (m.find()) {
            count++;
        }
        if (w.endsWith("e") && !w.endsWith("le") && count > 1) {
            count--;
        }
        return Math.max(1, count);
    }

    static List<String> sentences(String text) {
        List<String> out = new ArrayList<>();
        String cleaned = LATIN.matcher(text).replaceAll("x");
        int start = 0;
        Matcher m = SENTENCE_END.matcher(cleaned);
        while (m.find()) {
            add(out, cleaned.substring(start, m.end()));
            start = m.end();
        }
        add(out, cleaned.substring(start));
        return out;
    }

    private static void add(List<String> out, String sentence) {
        if (!words(sentence).isEmpty()) {
            out.add(sentence.strip());
        }
    }

    static List<String> words(String text) {
        List<String> out = new ArrayList<>();
        Matcher m = WORD.matcher(text);
        while (m.find()) {
            out.add(m.group());
        }
        return out;
    }

    private static Set<String> knownWords(Collection<String> terms) {
        Set<String> known = new HashSet<>();
        if (terms != null) {
            for (String term : terms) {
                if (term == null) {
                    continue;
                }
                for (String w : words(term)) {
                    String lower = w.toLowerCase(Locale.ROOT);
                    known.add(lower);
                    known.add(singular(lower));
                }
            }
        }
        return known;
    }

    private static String singular(String w) {
        if (w.endsWith("ies") && w.length() > 4) {
            return w.substring(0, w.length() - 3) + "y";
        }
        if (w.endsWith("es") && w.length() > 4 && (w.endsWith("ses") || w.endsWith("xes") || w.endsWith("ches"))) {
            return w.substring(0, w.length() - 2);
        }
        if (w.endsWith("s") && !w.endsWith("ss") && w.length() > 3) {
            return w.substring(0, w.length() - 1);
        }
        return w;
    }

    /** Toutes les formes anglaises d'un glossaire (mots reconnus comme termes). */
    public static List<String> formsOf(Glossary glossary) {
        return glossary.entries().stream().flatMap(e -> e.englishForms().stream()).toList();
    }
}
