package com.learnai.course;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Heuristique de langue pour les contenus rédigés (tests) : la prose (hors code, formules, liens) doit être de
 * l'anglais. Ne remplace pas une relecture éditoriale (docs/05-redaction-des-cours.md) mais détecte un passage
 * rédigé dans une autre langue, même court.
 */
public final class EnglishText {

    /** Mots-outils anglais très fréquents : ils forment environ un quart d'une prose anglaise. */
    static final Set<String> ENGLISH = Set.of("the", "a", "an", "of", "to", "and", "in", "is", "are", "it", "that",
            "for", "on", "with", "as", "by", "this", "be", "or", "from", "at", "you", "your", "can", "not", "each",
            "which", "when", "what", "how", "its", "one", "into", "than", "then", "if", "we", "they", "has", "have",
            "was", "were", "but", "so", "all", "more", "most", "only", "also", "use", "used", "every", "between");

    /**
     * Mots-outils français, espagnols, italiens, portugais et allemands absents de l'anglais technique (les
     * homographes anglais tels que « car », « plus », « par », « die », « mit », « du » sont exclus).
     */
    static final Set<String> FOREIGN = Set.of(
            // français
            "le", "les", "une", "est", "avec", "pour", "dans", "nous", "vous", "cours", "des", "et", "qui",
            "que", "sur", "pas", "aux", "ce", "cette", "ces", "sont", "mais", "ou", "leur", "leurs", "comme",
            "chaque", "entre", "aussi", "donc", "selon", "sous", "très", "peut", "être", "fait",
            "voici", "ainsi", "lorsque", "quand", "il", "elle", "ils", "elles", "notre", "votre", "nos", "vos",
            "au", "lui", "ont", "était", "été", "deux", "trois", "puis", "alors",
            // espagnol / italien / portugais / allemand
            "el", "los", "las", "una", "para", "por", "del", "como", "pero", "muy", "também", "não", "uma",
            "della", "sono", "che", "und", "der", "das", "ist", "nicht", "ein", "eine", "auf",
            "für", "sie", "wir", "auch");

    private static final Pattern FENCED_CODE = Pattern.compile("(?ms)^\\s{0,3}(`{3,}|~{3,}).*?^\\s{0,3}\\1[^\\n]*$");
    private static final Pattern DISPLAY_MATH = Pattern.compile("(?s)\\$\\$.*?\\$\\$");
    private static final Pattern INLINE_MATH = Pattern.compile("\\$[^$\\n]+\\$");
    private static final Pattern INLINE_CODE = Pattern.compile("`[^`\\n]*`");
    private static final Pattern LINK_TARGET = Pattern.compile("\\]\\([^)]*\\)");
    private static final Pattern WORD = Pattern.compile("[\\p{L}']+");
    /** Lettres latines accentuées ou ligaturées : absentes d'un texte anglais (hors code). */
    private static final Pattern NON_ENGLISH_LETTER = Pattern.compile("[À-ÖØ-öø-ÿŒœ]");

    private EnglishText() {
    }

    /** Texte rédigé, sans blocs de code, formules, code en ligne ni cibles de liens. */
    static String prose(String markdown) {
        String text = FENCED_CODE.matcher(markdown.replace("\r\n", "\n")).replaceAll(" ");
        text = DISPLAY_MATH.matcher(text).replaceAll(" ");
        text = INLINE_MATH.matcher(text).replaceAll(" ");
        text = INLINE_CODE.matcher(text).replaceAll(" ");
        return LINK_TARGET.matcher(text).replaceAll("] ");
    }

    static List<String> words(String prose) {
        List<String> words = new ArrayList<>();
        Matcher m = WORD.matcher(prose);
        while (m.find()) {
            words.add(m.group().toLowerCase(Locale.ROOT));
        }
        return words;
    }

    /** Problèmes détectés (vide = texte considéré comme anglais). */
    public static List<String> problems(String markdown) {
        String prose = prose(markdown);
        List<String> problems = new ArrayList<>();
        Matcher accent = NON_ENGLISH_LETTER.matcher(prose);
        if (accent.find()) {
            int from = Math.max(0, accent.start() - 20);
            problems.add("non-English letter near: " + prose.substring(from, Math.min(prose.length(), accent.end() + 20)));
        }
        List<String> words = words(prose);
        List<String> foreign = words.stream().filter(FOREIGN::contains).distinct().toList();
        if (!foreign.isEmpty()) {
            problems.add("foreign function words: " + foreign);
        }
        long english = words.stream().filter(ENGLISH::contains).count();
        if (words.size() < 20 || english * 100 < 15L * words.size()) {
            problems.add("too few English function words: " + english + "/" + words.size());
        }
        return problems;
    }
}
