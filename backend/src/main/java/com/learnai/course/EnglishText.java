package com.learnai.course;

import com.learnai.markdown.ProseMarkdown;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Heuristique de langue pour les contenus rédigés : la prose (hors code, formules, liens) doit être de
 * l'anglais correct. Ne remplace pas une relecture éditoriale (docs/05-redaction-des-cours.md) mais détecte :
 * <ul>
 *   <li>un passage rédigé dans une autre langue, même court (lettres accentuées, mots-outils étrangers, trop peu
 *   de mots-outils anglais) ;</li>
 *   <li>des fautes fréquentes d'anglais : mot répété (« the the »), article « a/an » incohérent avec le mot suivant,
 *   fautes d'orthographe courantes ({@link #MISSPELLINGS}), mélange d'orthographe britannique et américaine dans
 *   un même texte (« normalise » et « normalize »).</li>
 * </ul>
 * Un mot qu'un cours emploie légitimement (nom propre, citation) se déclare dans
 * {@code src/main/resources/english-exceptions.properties} ({@code <courseId>=mot1,mot2}) au lieu de modifier les
 * listes : voir {@link #exceptionsFor(String)}. Les locutions latines usuelles de l'anglais ({@link #LOAN_PHRASES})
 * sont acceptées.
 * <p>Story #115 : code PRINCIPAL (plus seulement les tests des fichiers livrés) : l'administration du contenu
 * l'applique aux cours, examens et flashcards modifiés en ligne ({@link #issues}) ; la grammaire (LanguageTool) reste
 * dans le projet séparé content-check.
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

    /** Locutions d'origine étrangère couramment employées en anglais : retirées avant les contrôles de mots. */
    static final List<String> LOAN_PHRASES = List.of("et al", "vice versa", "per se", "a priori", "a posteriori",
            "de facto", "ad hoc", "status quo", "et cetera");

    /** Fautes d'orthographe fréquentes (forme fautive -> forme correcte). */
    static final Map<String, String> MISSPELLINGS = Map.ofEntries(
            Map.entry("recieve", "receive"), Map.entry("recieved", "received"), Map.entry("seperate", "separate"),
            Map.entry("seperately", "separately"), Map.entry("occured", "occurred"), Map.entry("occurence", "occurrence"),
            Map.entry("accomodate", "accommodate"), Map.entry("untill", "until"), Map.entry("wich", "which"),
            Map.entry("teh", "the"), Map.entry("lenght", "length"), Map.entry("widht", "width"),
            Map.entry("heigth", "height"), Map.entry("definately", "definitely"), Map.entry("existance", "existence"),
            Map.entry("refered", "referred"), Map.entry("thier", "their"), Map.entry("arguement", "argument"),
            Map.entry("enviroment", "environment"), Map.entry("paramter", "parameter"),
            Map.entry("paramters", "parameters"), Map.entry("threshhold", "threshold"), Map.entry("accross", "across"),
            Map.entry("begining", "beginning"), Map.entry("sucess", "success"), Map.entry("succesful", "successful"),
            Map.entry("successfull", "successful"), Map.entry("calulate", "calculate"), Map.entry("algoritm", "algorithm"),
            Map.entry("alogrithm", "algorithm"), Map.entry("perfomance", "performance"), Map.entry("embeding", "embedding"),
            Map.entry("embedings", "embeddings"), Map.entry("retreival", "retrieval"), Map.entry("retreive", "retrieve"),
            Map.entry("neccessary", "necessary"), Map.entry("necesary", "necessary"), Map.entry("paralel", "parallel"),
            Map.entry("paralell", "parallel"), Map.entry("tranformer", "transformer"), Map.entry("atention", "attention"),
            Map.entry("dependant", "dependent"), Map.entry("independant", "independent"), Map.entry("wether", "whether"),
            Map.entry("alot", "a lot"),
            Map.entry("informations", "information"), Map.entry("datas", "data"),
            Map.entry("softwares", "software"), Map.entry("hardwares", "hardware"), Map.entry("feedbacks", "feedback"),
            Map.entry("explicitely", "explicitly"), Map.entry("consistant", "consistent"), Map.entry("simmilar", "similar"),
            Map.entry("similiar", "similar"), Map.entry("grammer", "grammar"), Map.entry("propogate", "propagate"),
            Map.entry("propogation", "propagation"), Map.entry("gradiant", "gradient"), Map.entry("matrixes", "matrices"),
            Map.entry("vertexes", "vertices"), Map.entry("optimisaton", "optimisation"), Map.entry("seach", "search"));

    /** Paires britannique / américain (hors familles -ise/-ize, traitées à part). */
    static final List<List<String>> SPELLING_PAIRS = List.of(
            List.of("colour", "color"), List.of("colours", "colors"), List.of("behaviour", "behavior"),
            List.of("behaviours", "behaviors"), List.of("centre", "center"), List.of("centred", "centered"),
            List.of("centres", "centers"), List.of("modelling", "modeling"), List.of("modelled", "modeled"),
            List.of("labelled", "labeled"), List.of("labelling", "labeling"), List.of("favour", "favor"),
            List.of("favourite", "favorite"), List.of("neighbour", "neighbor"), List.of("neighbours", "neighbors"),
            List.of("analyse", "analyze"), List.of("analysed", "analyzed"), List.of("analysing", "analyzing"),
            List.of("artefact", "artifact"), List.of("artefacts", "artifacts"), List.of("travelled", "traveled"),
            List.of("cancelled", "canceled"), List.of("licence", "license"), List.of("catalogue", "catalog"),
            List.of("programme", "program"), List.of("grey", "gray"), List.of("defence", "defense"),
            List.of("tokeniser", "tokenizer"), List.of("tokenisers", "tokenizers"));

    /** Familles -ise/-ize : « normalise », « normalised », « normalisation »… (radical + suffixe). */
    private static final Pattern ISE_FAMILY = Pattern.compile("^([a-z]{3,})i([sz])(e|es|ed|ing|ation|ations|er|ers)$");
    /** Mots en -ise qui n'ont pas de variante en -ize (ou l'inverse) : ne comptent pas comme britanniques. */
    private static final Set<String> ISE_ONLY = Set.of("advise", "advised", "advises", "advising", "advisers",
            "adviser", "comprise", "comprises", "comprised", "comprising", "compromise", "compromised", "concise",
            "devise", "devised", "disguise", "enterprise", "enterprises", "exercise", "exercises", "exercised",
            "expertise", "franchise", "improvise", "improvised", "merchandise", "noise", "noises", "otherwise",
            "precise", "premise", "premises", "promise", "promises", "promised", "raise", "raised", "raises",
            "raising", "revise", "revised", "revising", "rise", "rises", "supervise", "supervised", "supervising",
            "surprise", "surprised", "surprising", "televise", "wise", "likewise", "clockwise", "pairwise",
            "elementwise", "stepwise", "pointwise", "rowwise", "piecewise", "arise", "arises", "arising", "denoise",
            "denoised", "denoising", "size", "sizes", "sized", "prize", "seize", "seized", "capsize", "baptise");

    /** Mots qui commencent par une voyelle mais se prononcent avec une consonne : « a user », « a one-hot ». */
    private static final List<String> CONSONANT_SOUND_PREFIXES = List.of("uni", "use", "usu", "usa", "uti", "uri",
            "ure", "ubi", "euro", "eu", "one", "once", "ewe", "ufo");
    /** Mots qui commencent par un « h » muet : « an hour ». */
    private static final List<String> SILENT_H_PREFIXES = List.of("hour", "honest", "honour", "honor", "heir");
    /** Répétitions grammaticalement correctes. */
    private static final Set<String> ALLOWED_REPEATS = Set.of("that", "had", "is", "very", "bye");

    private static final Pattern WORD = Pattern.compile("[\\p{L}']+");
    /** Mot répété : même mot (insensible à la casse) séparé seulement par des blancs. */
    private static final Pattern REPEATED = Pattern.compile("(?i)\\b(\\p{L}+)[ \\t]+\\1\\b");
    /** Article suivi d'un mot en minuscules (les sigles et noms propres sont ignorés : « an LLM », « a GPU »). */
    private static final Pattern ARTICLE = Pattern.compile("\\b([Aa]n?)\\s+([a-z][a-z'-]*)");
    /** Lettres latines accentuées ou ligaturées : absentes d'un texte anglais (hors code). */
    private static final Pattern NON_ENGLISH_LETTER = Pattern.compile("[À-ÖØ-öø-ÿŒœ]");

    private static final String TOO_FEW_ENGLISH = "too few English function words: ";
    private static final String EXCEPTIONS_FILE = "english-exceptions.properties";
    private static Map<String, Set<String>> exceptions;

    private EnglishText() {
    }

    /**
     * Texte rédigé, sans blocs de code, formules, code en ligne, cibles de liens ni locutions latines. Le découpage
     * du Markdown est {@link ProseMarkdown} : le MÊME que celui du contrôle grammatical (content-check).
     */
    static String prose(String markdown) {
        String text = ProseMarkdown.prose(markdown);
        for (String phrase : LOAN_PHRASES) {
            text = Pattern.compile("(?i)\\b" + Pattern.quote(phrase) + "\\b").matcher(text).replaceAll(" ");
        }
        return text;
    }

    static List<String> words(String prose) {
        List<String> words = new ArrayList<>();
        Matcher m = WORD.matcher(prose);
        while (m.find()) {
            words.add(m.group().toLowerCase(Locale.ROOT));
        }
        return words;
    }

    /** Problèmes détectés (vide = texte considéré comme de l'anglais correct). */
    public static List<String> problems(String markdown) {
        return problems(markdown, Set.of());
    }

    /**
     * Problèmes détectés, en ignorant les mots {@code allowed} (exceptions déclarées pour ce texte : ils ne
     * comptent ni comme mots étrangers, ni comme fautes, ni pour le mélange d'orthographes).
     */
    public static List<String> problems(String markdown, Set<String> allowed) {
        Set<String> ok = allowed.stream().map(w -> w.toLowerCase(Locale.ROOT)).collect(Collectors.toSet());
        String prose = prose(markdown);
        List<String> problems = new ArrayList<>();
        Matcher accent = NON_ENGLISH_LETTER.matcher(prose);
        while (accent.find()) {
            String word = wordAround(prose, accent.start());
            if (!ok.contains(word.toLowerCase(Locale.ROOT))) {
                int from = Math.max(0, accent.start() - 20);
                problems.add("non-English letter near: "
                        + prose.substring(from, Math.min(prose.length(), accent.end() + 20)));
                break;
            }
        }
        List<String> words = words(prose);
        List<String> foreign = words.stream().filter(FOREIGN::contains).filter(w -> !ok.contains(w)).distinct().toList();
        if (!foreign.isEmpty()) {
            problems.add("foreign function words: " + foreign);
        }
        long english = words.stream().filter(ENGLISH::contains).count();
        if (words.size() < 20 || english * 100 < 15L * words.size()) {
            problems.add(TOO_FEW_ENGLISH + english + "/" + words.size());
        }
        List<String> misspelt = words.stream().filter(MISSPELLINGS::containsKey).filter(w -> !ok.contains(w))
                .distinct().map(w -> w + " -> " + MISSPELLINGS.get(w)).toList();
        if (!misspelt.isEmpty()) {
            problems.add("misspelt words: " + misspelt);
        }
        repeatedWords(prose, ok).ifPresent(problems::add);
        articleMistakes(prose, ok).ifPresent(problems::add);
        mixedSpellings(words, ok).ifPresent(problems::add);
        return problems;
    }

    private static String wordAround(String text, int index) {
        int start = index;
        int end = index;
        while (start > 0 && Character.isLetter(text.charAt(start - 1))) {
            start--;
        }
        while (end < text.length() && Character.isLetter(text.charAt(end))) {
            end++;
        }
        return text.substring(start, end);
    }

    private static java.util.Optional<String> repeatedWords(String prose, Set<String> ok) {
        Set<String> found = new LinkedHashSet<>();
        Matcher m = REPEATED.matcher(prose);
        while (m.find()) {
            String word = m.group(1).toLowerCase(Locale.ROOT);
            if (!ALLOWED_REPEATS.contains(word) && !ok.contains(word)) {
                found.add(m.group());
            }
        }
        return found.isEmpty() ? java.util.Optional.empty() : java.util.Optional.of("repeated word: " + found);
    }

    private static java.util.Optional<String> articleMistakes(String prose, Set<String> ok) {
        Set<String> found = new LinkedHashSet<>();
        Matcher m = ARTICLE.matcher(prose);
        while (m.find()) {
            String article = m.group(1).toLowerCase(Locale.ROOT);
            String next = m.group(2);
            if (ok.contains(next) || next.length() < 2) {
                continue; // lettre isolée (« a b c ») ou exception déclarée
            }
            boolean vowelSound = startsWithVowelSound(next);
            if (article.equals("a") && vowelSound || article.equals("an") && !vowelSound) {
                found.add(m.group(1) + " " + next);
            }
        }
        return found.isEmpty() ? java.util.Optional.empty() : java.util.Optional.of("article mismatch: " + found);
    }

    static boolean startsWithVowelSound(String word) {
        String w = word.toLowerCase(Locale.ROOT);
        if (w.length() > 1 && w.charAt(1) == '-') {
            return "aefhilmnorsx".indexOf(w.charAt(0)) >= 0; // lettre épelée : « an n-gram », « a k-fold »
        }
        if (SILENT_H_PREFIXES.stream().anyMatch(w::startsWith)) {
            return true;
        }
        if ("aeiou".indexOf(w.charAt(0)) < 0) {
            return false;
        }
        return CONSONANT_SOUND_PREFIXES.stream().noneMatch(w::startsWith);
    }

    private static java.util.Optional<String> mixedSpellings(List<String> words, Set<String> ok) {
        Set<String> present = words.stream().filter(w -> !ok.contains(w)).collect(Collectors.toSet());
        Set<String> mixed = new LinkedHashSet<>();
        for (List<String> pair : SPELLING_PAIRS) {
            if (present.contains(pair.get(0)) && present.contains(pair.get(1))) {
                mixed.add(pair.get(0) + "/" + pair.get(1));
            }
        }
        // Familles -ise/-ize : un même radical écrit des deux façons (« optimise » et « optimized »).
        Map<String, Set<Character>> letters = new HashMap<>();
        for (String w : present) {
            Matcher m = ISE_FAMILY.matcher(w);
            if (m.matches() && !ISE_ONLY.contains(w)) {
                letters.computeIfAbsent(m.group(1), k -> new java.util.TreeSet<>()).add(m.group(2).charAt(0));
            }
        }
        letters.forEach((stem, set) -> {
            if (set.size() > 1) {
                mixed.add(stem + "ise/" + stem + "ize");
            }
        });
        return mixed.isEmpty() ? java.util.Optional.empty()
                : java.util.Optional.of("mixed British/American spelling: " + new java.util.TreeSet<>(mixed));
    }

    /**
     * Story #115 : problèmes d'un texte {@code part} (« course », « exam », « flashcard x »...) du cours
     * {@code courseId}, préfixés par {@code part}, avec les exceptions du cours. {@code shortText} : texte court
     * (flashcard, examen de quelques questions) : la proportion de mots-outils anglais n'y est pas significative.
     */
    public static List<String> issues(String courseId, String part, String text, boolean shortText) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        return problems(text, exceptionsFor(courseId)).stream()
                .filter(p -> !shortText || !p.startsWith(TOO_FEW_ENGLISH))
                .map(p -> part + ": " + p).toList();
    }

    /**
     * Mots autorisés pour un cours (et son examen) : clé {@code <courseId>} du fichier
     * {@value #EXCEPTIONS_FILE} (ressource du classpath), valeurs séparées par des virgules. Vide si non déclaré.
     */
    public static Set<String> exceptionsFor(String courseId) {
        return exceptions().getOrDefault(courseId, Set.of());
    }

    /** Toutes les exceptions déclarées, par cours. */
    public static synchronized Map<String, Set<String>> exceptions() {
        if (exceptions == null) {
            Properties properties = new Properties();
            try (InputStream in = EnglishText.class.getClassLoader().getResourceAsStream(EXCEPTIONS_FILE)) {
                if (in != null) {
                    properties.load(in);
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            Map<String, Set<String>> read = new TreeMap<>();
            for (String key : properties.stringPropertyNames()) {
                read.put(key, Arrays.stream(properties.getProperty(key).split(","))
                        .map(String::trim).filter(s -> !s.isEmpty())
                        .map(s -> s.toLowerCase(Locale.ROOT)).collect(Collectors.toUnmodifiableSet()));
            }
            exceptions = Map.copyOf(read);
        }
        return exceptions;
    }
}
