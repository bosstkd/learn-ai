package com.learnai.exam;

import com.learnai.course.CourseSection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pertinence du lien question -> section (story #95), calcul pur utilisé par {@code ExamQualityTest} : les termes
 * de la question (énoncé + bonne réponse + explication : mots d'au moins 4 lettres, hors mots-outils, racine
 * grossière) sont cherchés dans chaque section du cours (titre + texte + points clés). La section liée doit en
 * partager au moins {@link #MIN_SHARED_TERMS} et au moins le tiers de la section la mieux placée
 * ({@code liée x RATIO >= meilleure}). Un décalage des numéros de section, ou une question reliée à une section
 * sans rapport, est ainsi détecté ; la relecture humaine reste juge du sens (case de la fiche de relecture).
 */
final class SectionRelevance {

    static final int MIN_SHARED_TERMS = 1;
    static final int RATIO = 3;

    private static final Pattern WORD = Pattern.compile("[a-z][a-z0-9_]+");
    private static final Set<String> STOP = Set.of(("the a an and or of to in is are be was were for on with as by"
            + " that this it its from at which what when how why does do not no can will would should could than"
            + " then into each their they them there these those more most such only also but if so very use used"
            + " using uses one two three your you we our has have had any all some other").split(" "));
    private static final List<String> SUFFIXES = List.of("ization", "isation", "ations", "ation", "ings", "ing",
            "ies", "es", "ed", "ly", "s");

    private SectionRelevance() {
    }

    /** Mot-outil ignoré (partagé avec {@link SectionSemantics}). */
    static boolean isStopWord(String word) {
        return STOP.contains(word);
    }

    /** Racine grossière d'un mot (assez pour rapprocher « splits »/« split », « training »/« train »). */
    static String stem(String word) {
        for (String suffix : SUFFIXES) {
            if (word.endsWith(suffix) && word.length() - suffix.length() >= 4) {
                return word.substring(0, word.length() - suffix.length());
            }
        }
        return word;
    }

    /** Termes significatifs d'un texte. */
    static Set<String> terms(String text) {
        Set<String> terms = new HashSet<>();
        Matcher m = WORD.matcher(text.toLowerCase(Locale.ROOT));
        while (m.find()) {
            String w = m.group();
            if (w.length() >= 4 && !STOP.contains(w)) {
                terms.add(stem(w));
            }
        }
        return terms;
    }

    /** Termes de la question : énoncé, bonne réponse (option juste ou réponses acceptées) et explication. */
    static Set<String> questionTerms(ExamDefinition.Question q) {
        String answer = q.isShortAnswer() ? String.join(" ", q.acceptedAnswers())
                : q.isTrueFalse() ? "" : q.options().stream().filter(o -> o.id().equals(q.correctOptionId()))
                        .map(ExamDefinition.Option::label).findFirst().orElse("");
        return terms(q.prompt() + " " + answer + " " + q.explanation());
    }

    static Set<String> sectionTerms(CourseSection s) {
        return terms(s.title() + "\n" + s.markdown() + "\n" + String.join("\n", s.keyTakeaways()));
    }

    /** Nombre de termes partagés avec chaque section (dans l'ordre des sections). */
    static int[] scores(ExamDefinition.Question q, List<CourseSection> sections) {
        Set<String> question = questionTerms(q);
        return sections.stream().mapToInt(s -> {
            Set<String> shared = new HashSet<>(sectionTerms(s));
            shared.retainAll(question);
            return shared.size();
        }).toArray();
    }

    /** La section {@code order} (à partir de 1) est-elle un lien plausible pour la question ? */
    static boolean isRelevant(ExamDefinition.Question q, int order, List<CourseSection> sections) {
        if (order < 1 || order > sections.size()) {
            return false;
        }
        int[] scores = scores(q, sections);
        int best = java.util.Arrays.stream(scores).max().orElse(0);
        int linked = scores[order - 1];
        return linked >= MIN_SHARED_TERMS && linked * RATIO >= best;
    }
}
