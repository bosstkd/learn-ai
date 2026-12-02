package com.learnai.course;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Découpe le Markdown d'un cours en sections : chaque titre de niveau 2 ({@code ## Titre}) ouvre une section.
 * Le texte placé avant le premier {@code ##} (titre H1 du fichier, par exemple) est ignoré.
 * Les lignes situées dans un bloc de code délimité (``` ou ~~~) ne sont jamais prises pour des titres.
 */
public final class CourseMarkdown {

    /** Une section doit se lire en 5 minutes au plus : environ 800 mots. */
    public static final int MAX_SECTION_WORDS = 800;

    /** Vitesse de lecture retenue pour un texte technique en anglais. */
    public static final int WORDS_PER_MINUTE = 200;

    /**
     * Temps de pratique d'un exemple de code (le reproduire, l'exécuter, le modifier), estimé d'après sa LONGUEUR :
     * {@link #PRACTICE_BASE_MINUTES} + une minute par tranche de {@link #PRACTICE_LINES_PER_MINUTE} lignes non
     * vides, plafonné à {@link #MAX_ESTIMATED_PRACTICE_MINUTES}, puis multiplié selon la DIFFICULTÉ déclarée dans
     * la ligne d'ouverture du bloc ({@code ```python difficulty=hard} : easy x0.5, normal x1 (défaut), hard x2,
     * arrondi supérieur). {@code practice=N} (0 à {@link #MAX_DECLARED_PRACTICE_MINUTES}) remplace l'estimation
     * (0 = exemple à lire seulement). Les blocs de texte brut ({@link #NON_PRACTICE_LANGUAGES} : sortie de
     * console, schéma...) ne comptent pas.
     */
    public static final int PRACTICE_BASE_MINUTES = 1;

    /** Lignes de code (non vides) pratiquées par minute au-delà de la base. */
    public static final int PRACTICE_LINES_PER_MINUTE = 5;

    /** Plafond de l'estimation automatique d'un bloc (avant difficulté) : au-delà, déclarer {@code practice=N}. */
    public static final int MAX_ESTIMATED_PRACTICE_MINUTES = 15;

    /** Valeur maximale acceptée pour {@code practice=N}. */
    public static final int MAX_DECLARED_PRACTICE_MINUTES = 120;

    /** Coefficients (en pourcentage) des difficultés déclarables par {@code difficulty=...}. */
    static final java.util.Map<String, Integer> DIFFICULTY_PERCENT = java.util.Map.of("easy", 50, "normal", 100,
            "hard", 200);

    /** Langages de bloc qui ne sont pas des exemples à pratiquer. */
    static final java.util.Set<String> NON_PRACTICE_LANGUAGES = java.util.Set.of("", "text", "txt", "plaintext", "output");

    private static final Pattern FENCE_INFO = Pattern.compile("^\\s{0,3}(`{3,}|~{3,})\\s*([^\\s`{]*)(.*)$");
    private static final Pattern ATTRIBUTE = Pattern.compile("(?:^|\\s)(practice|difficulty)=(\\S*)");
    private static final Pattern SECTION_HEADING = Pattern.compile("^##\\s+(.+?)\\s*#*\\s*$");
    private static final Pattern FENCE = Pattern.compile("^\\s{0,3}(`{3,}|~{3,})");
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}]");

    private CourseMarkdown() {
    }

    /**
     * @throws IllegalArgumentException aucune section, section vide ou section de plus de {@link #MAX_SECTION_WORDS} mots
     */
    public static List<CourseSection> split(String courseId, String markdown) {
        List<CourseSection> sections = new ArrayList<>();
        String title = null;
        StringBuilder body = new StringBuilder();
        String fence = null;
        for (String line : markdown.replace("\r\n", "\n").split("\n", -1)) {
            Matcher fenceMatcher = FENCE.matcher(line);
            if (fenceMatcher.find()) {
                String marker = fenceMatcher.group(1);
                if (fence == null) {
                    fence = marker;
                } else if (marker.charAt(0) == fence.charAt(0) && marker.length() >= fence.length()) {
                    fence = null;
                }
            }
            Matcher heading = SECTION_HEADING.matcher(line);
            if (fence == null && heading.matches()) {
                if (title != null) {
                    sections.add(section(courseId, sections.size() + 1, title, body.toString()));
                }
                title = heading.group(1);
                body.setLength(0);
            } else if (title != null) {
                body.append(line).append('\n');
            }
        }
        if (title != null) {
            sections.add(section(courseId, sections.size() + 1, title, body.toString()));
        }
        if (sections.isEmpty()) {
            throw new IllegalArgumentException("Course '" + courseId + "' has no '## ' section.");
        }
        return List.copyOf(sections);
    }

    /** Nombre de mots : jetons séparés par des blancs contenant au moins une lettre ou un chiffre (code compris). */
    public static int countWords(String text) {
        int count = 0;
        for (String token : text.trim().split("\\s+")) {
            if (WORD.matcher(token).find()) {
                count++;
            }
        }
        return count;
    }

    /**
     * Temps de lecture d'un cours = somme des temps de lecture de ses sections (0 sans contenu). C'est la part
     * « lecture » de la durée affichée dans la roadmap et sur la page du cours.
     */
    public static int totalMinutes(List<CourseSection> sections) {
        return sections.stream().mapToInt(CourseSection::readingMinutes).sum();
    }

    /**
     * Temps de pratique d'un cours = somme des temps de pratique de ses exemples de code (blocs délimités dont le
     * langage n'est pas du texte brut, voir {@link #PRACTICE_BASE_MINUTES}), toutes sections confondues.
     *
     * @throws IllegalArgumentException annotation {@code practice=}/{@code difficulty=} invalide
     */
    public static int practiceMinutes(List<CourseSection> sections) {
        return sections.stream().mapToInt(s -> codeExamples(s.markdown()).stream()
                .mapToInt(CodeExample::practiceMinutes).sum()).sum();
    }

    /**
     * Exemple de code à pratiquer : langage, nombre de lignes non vides, annotations de la ligne d'ouverture
     * ({@code declaredMinutes} = {@code practice=N} ou {@code null} ; {@code difficulty} = easy|normal|hard).
     */
    record CodeExample(String language, int lines, Integer declaredMinutes, String difficulty) {

        /** Estimation (voir {@link CourseMarkdown#PRACTICE_BASE_MINUTES}). */
        int practiceMinutes() {
            if (declaredMinutes != null) {
                return declaredMinutes;
            }
            int byLength = Math.min(MAX_ESTIMATED_PRACTICE_MINUTES,
                    PRACTICE_BASE_MINUTES + (lines + PRACTICE_LINES_PER_MINUTE - 1) / PRACTICE_LINES_PER_MINUTE);
            return Math.max(1, (byLength * DIFFICULTY_PERCENT.get(difficulty) + 99) / 100);
        }
    }

    /** Blocs de code délimités à pratiquer dans un texte Markdown (hors texte brut), dans l'ordre. */
    static List<CodeExample> codeExamples(String markdown) {
        List<CodeExample> examples = new ArrayList<>();
        String fence = null;
        String language = null;
        String attributes = null;
        int lines = 0;
        for (String line : markdown.replace("\r\n", "\n").split("\n", -1)) {
            Matcher m = FENCE_INFO.matcher(line);
            if (fence != null && m.find() && m.group(2).isEmpty() && m.group(3).isBlank()
                    && m.group(1).charAt(0) == fence.charAt(0) && m.group(1).length() >= fence.length()) {
                if (!NON_PRACTICE_LANGUAGES.contains(language)) {
                    examples.add(example(language, lines, attributes));
                }
                fence = null;
            } else if (fence != null) {
                if (!line.isBlank()) {
                    lines++;
                }
            } else if (m.reset().find()) {
                fence = m.group(1);
                language = m.group(2).toLowerCase(java.util.Locale.ROOT);
                attributes = m.group(3);
                lines = 0;
            }
        }
        return examples;
    }

    private static CodeExample example(String language, int lines, String attributes) {
        Integer declared = null;
        String difficulty = "normal";
        Matcher a = ATTRIBUTE.matcher(attributes);
        while (a.find()) {
            String value = a.group(2);
            if (a.group(1).equals("practice")) {
                if (!value.matches("\\d{1,3}") || Integer.parseInt(value) > MAX_DECLARED_PRACTICE_MINUTES) {
                    throw new IllegalArgumentException("Invalid practice=" + value + " on a '" + language
                            + "' code block (0 to " + MAX_DECLARED_PRACTICE_MINUTES + " minutes).");
                }
                declared = Integer.parseInt(value);
            } else {
                if (!DIFFICULTY_PERCENT.containsKey(value)) {
                    throw new IllegalArgumentException("Invalid difficulty=" + value + " on a '" + language
                            + "' code block (easy, normal or hard).");
                }
                difficulty = value;
            }
        }
        return new CodeExample(language, lines, declared, difficulty);
    }

    public static int readingMinutes(int words) {
        return Math.max(1, (words + WORDS_PER_MINUTE - 1) / WORDS_PER_MINUTE);
    }

    private static CourseSection section(String courseId, int order, String title, String rawBody) {
        String body = rawBody.strip();
        if (body.isEmpty()) {
            throw new IllegalArgumentException("Section '" + title + "' of course '" + courseId + "' is empty.");
        }
        int words = countWords(title) + countWords(body);
        if (words > MAX_SECTION_WORDS) {
            throw new IllegalArgumentException("Section '" + title + "' of course '" + courseId + "' has " + words
                    + " words (max " + MAX_SECTION_WORDS + ").");
        }
        return new CourseSection(order, title, body + "\n", words, readingMinutes(words));
    }
}
