package com.learnai.content;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.languagetool.AnalyzedSentence;
import org.languagetool.AnalyzedToken;
import org.languagetool.AnalyzedTokenReadings;
import org.languagetool.JLanguageTool;

/**
 * Accord sujet-verbe que LanguageTool laisse passer (« The results was better », « These layers has… »,
 * « Each model have… ») : règles du projet appliquées aux phrases étiquetées par LanguageTool (catégories
 * grammaticales Penn : NN singulier, NNS pluriel, JJ adjectif…). Le groupe nominal sujet = déterminant + jusqu'à
 * {@value #MAX_MODIFIERS} mots (adjectifs ou noms) + nom noyau, suivi DIRECTEMENT du verbe conjugué ; le noyau
 * doit être sans ambiguïté (seulement singulier ou seulement pluriel), et le groupe en POSITION DE SUJET : en début
 * de phrase, après une ponctuation ou un mot qui ouvre une proposition (and, but, when, that…), jamais après une
 * préposition ou un verbe (« in many trials is », « comparing two variants is », « how many parameters does » sont
 * des compléments). Règles :
 * <ul>
 *   <li>{@value #SINGULAR_SUBJECT} : déterminant singulier (this, that, each, every, another, either, neither)
 *   + nom singulier + verbe pluriel (are, were, have, do…) ;</li>
 *   <li>{@value #PLURAL_SUBJECT} : déterminant pluriel (these, those, many, several, both, few, multiple, nombres
 *   2 à 10) ou « the » + nom pluriel + verbe singulier (is, was, has, does…) ;</li>
 *   <li>{@value #PRONOUN_SUBJECT} : they/we/you + verbe singulier ; he/she/it + verbe pluriel, sauf après un
 *   auxiliaire ou un verbe qui appelle l'infinitif (« does it have », « let it do »).</li>
 * </ul>
 * Un faux positif se déclare comme les autres alertes dans {@code grammar-exceptions.txt}.
 */
public final class AgreementCheck {

    public static final String SINGULAR_SUBJECT = "LEARNAI_SINGULAR_SUBJECT_PLURAL_VERB";
    public static final String PLURAL_SUBJECT = "LEARNAI_PLURAL_SUBJECT_SINGULAR_VERB";
    public static final String PRONOUN_SUBJECT = "LEARNAI_PRONOUN_VERB_AGREEMENT";
    /** Règles du projet et ce qu'elles vérifient. */
    public static final Map<String, String> RULES = Map.of(
            SINGULAR_SUBJECT, "singular determiner + singular noun followed by a plural verb",
            PLURAL_SUBJECT, "plural determiner (or the) + plural noun followed by a singular verb",
            PRONOUN_SUBJECT, "subject pronoun followed by a verb of the wrong number");
    static final int MAX_MODIFIERS = 3;

    private static final Set<String> SINGULAR_DETERMINERS = Set.of("this", "that", "each", "every", "another",
            "either", "neither");
    private static final Set<String> PLURAL_DETERMINERS = Set.of("these", "those", "many", "several", "both", "few",
            "multiple", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten");
    private static final Set<String> PLURAL_VERBS = Set.of("are", "were", "have", "do", "don't", "aren't",
            "weren't", "haven't");
    private static final Set<String> SINGULAR_VERBS = Set.of("is", "was", "has", "does", "doesn't", "isn't",
            "wasn't", "hasn't");
    private static final Set<String> PLURAL_PRONOUNS = Set.of("they", "we", "you");
    private static final Set<String> SINGULAR_PRONOUNS = Set.of("he", "she", "it");
    /** Verbes pluriels repérés après he/she/it (« were » exclu : subjonctif « as if it were »). */
    private static final Set<String> PLURAL_VERBS_AFTER_PRONOUN = Set.of("are", "have", "do", "don't", "aren't",
            "haven't");
    /** Mots après lesquels he/she/it est suivi d'un infinitif (question, modal, causatif). */
    private static final Set<String> INFINITIVE_TRIGGERS = Set.of("do", "does", "did", "will", "would", "can",
            "could", "should", "shall", "may", "might", "must", "let", "lets", "make", "makes", "made", "help",
            "helps", "to", "doesn't", "didn't", "won't", "can't", "cannot", "couldn't", "wouldn't", "shouldn't");

    /** Mots après lesquels commence une proposition (le groupe nominal suivant peut en être le sujet). */
    private static final Set<String> CLAUSE_OPENERS = Set.of("and", "but", "or", "so", "because", "when", "while",
            "if", "although", "though", "since", "that", "which", "then", "where", "whereas", "unless", "once",
            "until", "after", "before", "now", "here", "also", "yet", "otherwise", "instead", "however", "thus",
            "therefore", "hence");
    /** Catégories qui ne sont jamais des modificateurs du nom (préposition, conjonction, déterminant…). */
    private static final List<String> NOT_MODIFIERS = List.of("IN", "CC", "DT", "TO", "PRP", "MD", "WDT", "WP", "WRB");

    private final JLanguageTool tool;

    AgreementCheck(JLanguageTool tool) {
        this.tool = tool;
    }

    /** Accord fautif : règle, mots visés (sujet … verbe), phrase. */
    public record Mistake(String ruleId, String covered, String sentence) {
    }

    /** Fautes d'accord du texte brut (prose déjà débarrassée du Markdown, du code et des maths). */
    public List<Mistake> check(String plainText) {
        List<AnalyzedSentence> sentences;
        try {
            synchronized (tool) {
                sentences = tool.analyzeText(plainText);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        List<Mistake> mistakes = new ArrayList<>();
        for (AnalyzedSentence sentence : sentences) {
            check(sentence, mistakes);
        }
        return mistakes;
    }

    private static void check(AnalyzedSentence sentence, List<Mistake> mistakes) {
        AnalyzedTokenReadings[] tokens = sentence.getTokensWithoutWhitespace();
        String text = sentence.getText().trim().replace('\n', ' ');
        for (int i = 1; i < tokens.length; i++) {
            String word = lower(tokens[i]);
            String previous = i > 1 ? lower(tokens[i - 1]) : "";
            boolean subjectPosition = subjectPosition(tokens, i);
            if (SINGULAR_DETERMINERS.contains(word) && subjectPosition) {
                nounPhrase(tokens, i, true, PLURAL_VERBS, SINGULAR_SUBJECT, text, mistakes);
            } else if ((PLURAL_DETERMINERS.contains(word) || word.equals("the")) && subjectPosition) {
                nounPhrase(tokens, i, false, SINGULAR_VERBS, PLURAL_SUBJECT, text, mistakes);
            } else if (i + 1 < tokens.length && !INFINITIVE_TRIGGERS.contains(previous)) {
                String verb = lower(tokens[i + 1]);
                if ((PLURAL_PRONOUNS.contains(word) && SINGULAR_VERBS.contains(verb))
                        || (SINGULAR_PRONOUNS.contains(word) && PLURAL_VERBS_AFTER_PRONOUN.contains(verb))) {
                    mistakes.add(new Mistake(PRONOUN_SUBJECT, tokens[i].getToken() + " " + tokens[i + 1].getToken(),
                            text));
                }
            }
        }
    }

    /**
     * Groupe nominal commençant au déterminant {@code start} : modificateurs (adjectifs, noms) puis noyau suivi d'un
     * verbe de {@code wrongVerbs} ; faute si le noyau a le nombre {@code singular} sans ambiguïté.
     */
    private static void nounPhrase(AnalyzedTokenReadings[] tokens, int start, boolean singular, Set<String> wrongVerbs,
                                   String ruleId, String text, List<Mistake> mistakes) {
        for (int head = start + 1; head <= start + 1 + MAX_MODIFIERS && head + 1 < tokens.length; head++) {
            AnalyzedTokenReadings candidate = tokens[head];
            if (wrongVerbs.contains(lower(tokens[head + 1]))) {
                if (singular ? onlySingularNoun(candidate) : onlyPluralNoun(candidate)) {
                    StringBuilder covered = new StringBuilder();
                    for (int k = start; k <= head + 1; k++) {
                        covered.append(k > start ? " " : "").append(tokens[k].getToken());
                    }
                    mistakes.add(new Mistake(ruleId, covered.toString(), text));
                }
                return;
            }
            if (!modifier(candidate)) {
                return;
            }
        }
    }

    /** Le mot {@code i} ouvre-t-il une proposition (début, ponctuation, mot de liaison) ? */
    private static boolean subjectPosition(AnalyzedTokenReadings[] tokens, int i) {
        if (i <= 1) {
            return true;
        }
        String previous = tokens[i - 1].getToken();
        return previous.matches("[,;:(\"“—–-]") || CLAUSE_OPENERS.contains(previous.toLowerCase(Locale.ROOT));
    }

    private static boolean modifier(AnalyzedTokenReadings token) {
        for (String tag : NOT_MODIFIERS) {
            if (token.hasPosTag(tag)) {
                return false;
            }
        }
        return token.hasPosTagStartingWith("JJ") || token.hasPosTagStartingWith("NN")
                || token.hasPosTag("VBN") || token.hasPosTag("VBG");
    }

    private static boolean onlySingularNoun(AnalyzedTokenReadings token) {
        boolean singular = false;
        for (AnalyzedToken reading : token.getReadings()) {
            String tag = reading.getPOSTag();
            if (tag == null) {
                continue;
            }
            if (tag.startsWith("NNS") || tag.startsWith("NNPS")) {
                return false;
            }
            if (tag.equals("NN") || tag.equals("NNP") || tag.startsWith("NN:")) {
                singular = true;
            }
        }
        return singular && !token.getToken().contains("_");
    }

    private static boolean onlyPluralNoun(AnalyzedTokenReadings token) {
        boolean plural = false;
        for (AnalyzedToken reading : token.getReadings()) {
            String tag = reading.getPOSTag();
            if (tag == null) {
                continue;
            }
            if (tag.equals("NN") || tag.startsWith("NN:") || tag.equals("NNP")) {
                return false;
            }
            if (tag.startsWith("NNS") || tag.startsWith("NNPS")) {
                plural = true;
            }
        }
        return plural;
    }

    private static String lower(AnalyzedTokenReadings token) {
        return token.getToken().toLowerCase(Locale.ROOT).replace('’', '\'');
    }
}
