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
 * {@value #MAX_MODIFIERS} mots (adjectifs ou noms) + nom noyau, suivi du verbe conjugué ; story #97 : entre le
 * noyau et le verbe peuvent s'intercaler jusqu'à {@value #MAX_ADVERBS} adverbes (« These models often has ») et un
 * complément en « of » (« The weights of the hidden layer is », « This list of values are ») : l'accord suit le
 * NOYAU, pas le nom le plus proche ; « each/one/either/neither of the + pluriel » est singulier (« One of the models
 * are ») ; le noyau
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
 *   <li>{@value #COORDINATED_SUBJECT} (story #105) : deux groupes nominaux SUJETS reliés par « and » + verbe singulier
 *   (« The encoder and the decoder is », « The weight and bias has ») : le premier commence par un déterminant
 *   (the, a, its…, jamais each/every) et son noyau est suivi de « and » ; le second a un déterminant (puis
 *   modificateurs et noyau) ou se réduit à un seul nom, suivi du verbe.</li>
 * </ul>
 * Story #105 : une INCISE peut séparer le sujet du verbe : entre parenthèses, ou entre virgules si elle commence par
 * une préposition, un adverbe ou un relatif « which/who » (« The weights, after training, is », « These models,
 * which are large, has ») : jusqu'à {@value #MAX_INCISE_TOKENS} mots. Restent invisibles : les relatives SANS
 * virgules (« The model that we trained are »), les sujets coordonnés par or/nor/either…or.
 * Un faux positif se déclare comme les autres alertes dans {@code grammar-exceptions.txt}.
 */
public final class AgreementCheck {

    public static final String SINGULAR_SUBJECT = "LEARNAI_SINGULAR_SUBJECT_PLURAL_VERB";
    public static final String PLURAL_SUBJECT = "LEARNAI_PLURAL_SUBJECT_SINGULAR_VERB";
    public static final String PRONOUN_SUBJECT = "LEARNAI_PRONOUN_VERB_AGREEMENT";
    public static final String COORDINATED_SUBJECT = "LEARNAI_COORDINATED_SUBJECT_SINGULAR_VERB";
    /** Règles du projet et ce qu'elles vérifient. */
    public static final Map<String, String> RULES = Map.of(
            SINGULAR_SUBJECT, "singular determiner + singular noun followed by a plural verb",
            PLURAL_SUBJECT, "plural determiner (or the) + plural noun followed by a singular verb",
            PRONOUN_SUBJECT, "subject pronoun followed by a verb of the wrong number",
            COORDINATED_SUBJECT, "two subjects joined by and followed by a singular verb");
    static final int MAX_MODIFIERS = 3;
    static final int MAX_ADVERBS = 2;
    /** Longueur maximale (mots, ponctuation comprise) d'une incise entre le sujet et le verbe. */
    static final int MAX_INCISE_TOKENS = 8;
    /** Déterminants d'un premier sujet coordonné (each/every exclus : « each X and Y is » est singulier). */
    private static final Set<String> COORDINATED_DETERMINERS = Set.of("the", "a", "an", "this", "that", "its",
            "their", "our", "your", "my", "his", "her");
    /** Relatifs qui ouvrent une incise entre virgules. */
    private static final Set<String> INCISE_RELATIVES = Set.of("which", "who", "whose");

    /** « each of the models… » : le sujet est singulier quel que soit le nom après « of ». */
    private static final Set<String> SINGULAR_OF_SUBJECTS = Set.of("each", "one", "either", "neither");
    /** Déterminants admis en tête du complément en « of ». */
    private static final Set<String> OF_DETERMINERS = Set.of("the", "a", "an", "this", "that", "these", "those",
            "its", "their", "our", "your", "my", "his", "her", "each", "every", "all");
    /** Adverbes courants qui ne se terminent pas par -ly (les adverbes en -ly étiquetés RB sont aussi admis). */
    private static final Set<String> ADVERBS = Set.of("often", "also", "still", "always", "never", "only", "just",
            "already", "sometimes", "rarely", "even", "usually", "seldom");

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
            if (COORDINATED_DETERMINERS.contains(word) && subjectPosition) {
                int verb = coordinatedSubject(tokens, i);
                if (verb > 0) {
                    mistakes.add(new Mistake(COORDINATED_SUBJECT, covered(tokens, i, verb), text));
                    continue;
                }
            }
            if (SINGULAR_OF_SUBJECTS.contains(word) && subjectPosition && i + 1 < tokens.length
                    && lower(tokens[i + 1]).equals("of")) {
                int verb = ofComplement(tokens, i + 2, PLURAL_VERBS, true);
                if (verb > 0) {
                    mistakes.add(new Mistake(SINGULAR_SUBJECT, covered(tokens, i, verb), text));
                }
            } else if (SINGULAR_DETERMINERS.contains(word) && subjectPosition) {
                nounPhrase(tokens, i, true, PLURAL_VERBS, SINGULAR_SUBJECT, text, mistakes);
            } else if ((PLURAL_DETERMINERS.contains(word) || word.equals("the")) && subjectPosition) {
                nounPhrase(tokens, i, false, SINGULAR_VERBS, PLURAL_SUBJECT, text, mistakes);
            } else if (i + 1 < tokens.length && !INFINITIVE_TRIGGERS.contains(previous)) {
                int at = afterAdverbs(tokens, i + 1);
                String verb = at < tokens.length ? lower(tokens[at]) : "";
                if ((PLURAL_PRONOUNS.contains(word) && SINGULAR_VERBS.contains(verb))
                        || (SINGULAR_PRONOUNS.contains(word) && PLURAL_VERBS_AFTER_PRONOUN.contains(verb))) {
                    mistakes.add(new Mistake(PRONOUN_SUBJECT, covered(tokens, i, at), text));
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
            boolean headNumber = singular ? onlySingularNoun(candidate) : onlyPluralNoun(candidate);
            int verb = afterAdverbs(tokens, head + 1);
            if (verb < tokens.length && wrongVerbs.contains(lower(tokens[verb]))) {
                if (headNumber) {
                    mistakes.add(new Mistake(ruleId, covered(tokens, start, verb), text));
                }
                return;
            }
            if (headNumber && lower(tokens[head + 1]).equals("of")) {
                int ofVerb = ofComplement(tokens, head + 2, wrongVerbs, false);
                if (ofVerb > 0) {
                    mistakes.add(new Mistake(ruleId, covered(tokens, start, ofVerb), text));
                }
                return;
            }
            if (!modifier(candidate)) {
                return;
            }
        }
    }

    /**
     * Complément en « of » commençant à {@code start} : déterminant facultatif, modificateurs, nom (pluriel sans
     * ambiguïté si {@code pluralNoun}), adverbes, puis verbe de {@code verbs} : position du verbe, sinon -1.
     */
    private static int ofComplement(AnalyzedTokenReadings[] tokens, int start, Set<String> verbs, boolean pluralNoun) {
        int k = start;
        if (k < tokens.length && OF_DETERMINERS.contains(lower(tokens[k]))) {
            k++;
        }
        for (int noun = k; noun <= k + MAX_MODIFIERS && noun + 1 < tokens.length; noun++) {
            AnalyzedTokenReadings candidate = tokens[noun];
            int verb = afterAdverbs(tokens, noun + 1);
            if (verb < tokens.length && verbs.contains(lower(tokens[verb]))) {
                boolean isNoun = pluralNoun ? onlyPluralNoun(candidate) : candidate.hasPosTagStartingWith("NN");
                return isNoun ? verb : -1;
            }
            if (!modifier(candidate)) {
                return -1;
            }
        }
        return -1;
    }

    /**
     * Sujets coordonnés commençant au déterminant {@code start} : position du verbe SINGULIER qui les suit, -1 sinon
     * (voir {@link #COORDINATED_SUBJECT}).
     */
    private static int coordinatedSubject(AnalyzedTokenReadings[] tokens, int start) {
        for (int head = start + 1; head <= start + 1 + MAX_MODIFIERS && head + 2 < tokens.length; head++) {
            AnalyzedTokenReadings candidate = tokens[head];
            // Après un premier nom, un mot qui peut être un verbe conjugué (« The model trains and the loss is »)
            // n'est pas le noyau : c'est le verbe d'une proposition.
            // (l'étiqueteur garde souvent la seule lecture « nom pluriel » et fait de « model » un adjectif : tout
            // pluriel en -s après un modificateur est traité comme un verbe possible, quitte à manquer « The hidden
            // layers and the bias is »).
            boolean finiteVerb = head > start + 1 && (candidate.hasPosTag("VBZ") || candidate.hasPosTag("VBP")
                    || candidate.hasPosTag("VBD") || (onlyPluralNoun(candidate) && lower(candidate).endsWith("s")));
            if (lower(tokens[head + 1]).equals("and") && noun(candidate) && !finiteVerb) {
                return secondSubject(tokens, head + 2);
            }
            if (!modifier(candidate)) {
                return -1;
            }
        }
        return -1;
    }

    private static int secondSubject(AnalyzedTokenReadings[] tokens, int start) {
        if (OF_DETERMINERS.contains(lower(tokens[start]))) {
            for (int head = start + 1; head <= start + 1 + MAX_MODIFIERS && head + 1 < tokens.length; head++) {
                int verb = afterAdverbs(tokens, head + 1);
                if (verb < tokens.length && SINGULAR_VERBS.contains(lower(tokens[verb]))) {
                    return noun(tokens[head]) ? verb : -1;
                }
                if (!modifier(tokens[head])) {
                    return -1;
                }
            }
            return -1;
        }
        int verb = afterAdverbs(tokens, start + 1);
        return noun(tokens[start]) && verb < tokens.length && SINGULAR_VERBS.contains(lower(tokens[verb])) ? verb : -1;
    }

    private static boolean noun(AnalyzedTokenReadings token) {
        return token.hasPosTagStartingWith("NN") && !token.getToken().contains("_");
    }

    /**
     * Position du verbe attendu à partir de {@code start} : après au plus {@value #MAX_ADVERBS} adverbes et au plus
     * une incise (voir la classe), avant ou après les adverbes.
     */
    private static int afterAdverbs(AnalyzedTokenReadings[] tokens, int start) {
        int k = adverbs(tokens, start);
        int afterIncise = incise(tokens, k);
        return afterIncise == k ? k : adverbs(tokens, afterIncise);
    }

    private static int adverbs(AnalyzedTokenReadings[] tokens, int start) {
        int k = start;
        while (k < tokens.length && k - start < MAX_ADVERBS && adverb(tokens[k])) {
            k++;
        }
        return k;
    }

    /** Position après l'incise qui commence en {@code start} ({@code start} s'il n'y en a pas). */
    private static int incise(AnalyzedTokenReadings[] tokens, int start) {
        if (start + 2 >= tokens.length) {
            return start;
        }
        String open = tokens[start].getToken();
        String close;
        if (open.equals("(")) {
            close = ")";
        } else if (open.equals(",") && (tokens[start + 1].hasPosTag("IN") || adverb(tokens[start + 1])
                || INCISE_RELATIVES.contains(lower(tokens[start + 1])))) {
            close = ",";
        } else {
            return start;
        }
        for (int k = start + 2; k < tokens.length && k <= start + MAX_INCISE_TOKENS + 1; k++) {
            if (tokens[k].getToken().equals(close)) {
                return k + 1;
            }
        }
        return start;
    }

    private static boolean adverb(AnalyzedTokenReadings token) {
        String word = lower(token);
        return ADVERBS.contains(word) || (word.endsWith("ly") && token.hasPosTag("RB")
                && !token.hasPosTagStartingWith("NN") && !token.hasPosTagStartingWith("JJ"));
    }

    private static String covered(AnalyzedTokenReadings[] tokens, int from, int to) {
        StringBuilder covered = new StringBuilder();
        for (int k = from; k <= to; k++) {
            covered.append(k > from ? " " : "").append(tokens[k].getToken());
        }
        return covered.toString();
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
