package com.learnai.exam;

import java.text.Normalizer;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Détection des PARAPHRASES entre deux questions (story #112, fonction pure) : avant, seule l'identité exacte des
 * énoncés était contrôlée et une reformulation proche passait. Les questions sont réduites à leurs TERMES
 * (minuscules, mots-outils anglais retirés, racine grossière, nombres écrits en lettres jusqu'à dix = chiffres) et
 * comparées par l'indice de Jaccard :
 * <ul>
 *   <li>{@link #SAME_WORDING} : mêmes termes, dans n'importe quel ordre ;</li>
 *   <li>{@link #SAME_ANSWER_WORDING} + {@link #SAME_ANSWER} : énoncés proches ET même réponse attendue (option juste
 *   ou 1re réponse acceptée) : la même connaissance est testée avec d'autres mots (synonymes).</li>
 * </ul>
 * Une affirmation vrai/faux qui reprend les termes d'une question (« ReLU returns zero for a negative input. » /
 * « What does ReLU return for a negative input? ») relève de la première règle.
 * Seuils choisis avec de la marge au-dessus des contenus livrés (max. observé : 0,62 pour les énoncés, 0 pour une
 * même réponse) ; approche lexicale : une paraphrase sans terme commun ni même réponse n'est pas vue.
 */
public final class PromptSimilarity {

    /** Termes communs (Jaccard) au-delà desquels deux énoncés sont la même question. */
    public static final double SAME_WORDING = 0.7;
    /** Termes communs suffisants quand la réponse attendue est la même. */
    public static final double SAME_ANSWER_WORDING = 0.3;
    /** Réponses attendues considérées comme identiques (Jaccard de leurs termes). */
    public static final double SAME_ANSWER = 0.6;

    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}_]+");
    private static final Set<String> STOP_WORDS = Set.of(("a an the of to in on for and or is are was were be been "
            + "being it its this that these those what which who whom whose when where why how does do did can could "
            + "should would will may might must with without by from as at into than then there their they them you "
            + "your we our not no yes if so such about over under between after before during each every any all "
            + "some most more less many much also only very just true false following best").split(" "));
    private static final Map<String, String> NUMBERS = Map.ofEntries(Map.entry("zero", "0"), Map.entry("one", "1"),
            Map.entry("two", "2"), Map.entry("three", "3"), Map.entry("four", "4"), Map.entry("five", "5"),
            Map.entry("six", "6"), Map.entry("seven", "7"), Map.entry("eight", "8"), Map.entry("nine", "9"),
            Map.entry("ten", "10"));
    private static final List<String> SUFFIXES = List.of("ization", "isation", "ations", "ation", "ingly", "ings",
            "ing", "ness", "ments", "ment", "ies", "ied", "es", "ed", "ly", "s");

    private PromptSimilarity() {
    }

    /** Termes d'un texte (pur). */
    static Set<String> terms(String text) {
        Set<String> terms = new HashSet<>();
        if (text == null) {
            return terms;
        }
        Matcher m = WORD.matcher(Normalizer.normalize(text, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT));
        while (m.find()) {
            String w = NUMBERS.getOrDefault(m.group(), m.group());
            if (STOP_WORDS.contains(w) || (w.length() < 2 && !Character.isDigit(w.charAt(0)))) {
                continue;
            }
            terms.add(stem(w));
        }
        return terms;
    }

    private static String stem(String word) {
        for (String suffix : SUFFIXES) {
            if (word.length() - suffix.length() >= 3 && word.endsWith(suffix)) {
                return word.substring(0, word.length() - suffix.length());
            }
        }
        return word;
    }

    /** Indice de Jaccard de deux ensembles de termes (0 si les deux sont vides). */
    static double jaccard(Set<String> a, Set<String> b) {
        Set<String> union = new HashSet<>(a);
        union.addAll(b);
        if (union.isEmpty()) {
            return 0;
        }
        Set<String> common = new HashSet<>(a);
        common.retainAll(b);
        return (double) common.size() / union.size();
    }

    /** Texte de la réponse attendue (libellé de l'option juste, 1re réponse acceptée) ; null pour un vrai/faux. */
    static String answerText(ExamDefinition.Question q) {
        if (q.isTrueFalse()) {
            return null;
        }
        if (q.isShortAnswer()) {
            return q.acceptedAnswers().isEmpty() ? null : q.acceptedAnswers().get(0);
        }
        return q.options().stream().filter(o -> o.id().equals(q.correctOptionId()))
                .map(ExamDefinition.Option::label).findFirst().orElse(null);
    }

    /**
     * Motif (anglais) si {@code a} et {@code b} sont des paraphrases l'une de l'autre, vide sinon. Symétrique.
     */
    public static Optional<String> paraphrase(ExamDefinition.Question a, ExamDefinition.Question b) {
        Set<String> pa = terms(a.prompt());
        Set<String> pb = terms(b.prompt());
        double wording = jaccard(pa, pb);
        if (wording >= SAME_WORDING) {
            return Optional.of("same wording (" + percent(wording) + " of terms in common)");
        }
        String ra = answerText(a);
        String rb = answerText(b);
        if (ra != null && rb != null && wording >= SAME_ANSWER_WORDING && sameAnswer(ra, rb)) {
            return Optional.of("same answer and close wording (" + percent(wording) + " of terms in common)");
        }
        return Optional.empty();
    }

    private static boolean sameAnswer(String a, String b) {
        if (ExamDefinition.normalizeAnswer(a).equals(ExamDefinition.normalizeAnswer(b))) {
            return true;
        }
        Set<String> ta = terms(a);
        Set<String> tb = terms(b);
        return !ta.isEmpty() && !tb.isEmpty() && jaccard(ta, tb) >= SAME_ANSWER;
    }

    private static String percent(double value) {
        return Math.round(value * 100) + " %";
    }
}
