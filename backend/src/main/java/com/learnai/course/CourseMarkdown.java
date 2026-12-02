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
     * Durée estimée d'un cours = somme des temps de lecture de ses sections (0 sans contenu). C'est la seule
     * source de la durée affichée dans la roadmap et sur la page du cours.
     */
    public static int totalMinutes(List<CourseSection> sections) {
        return sections.stream().mapToInt(CourseSection::readingMinutes).sum();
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
