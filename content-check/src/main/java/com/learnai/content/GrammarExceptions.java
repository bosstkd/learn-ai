package com.learnai.content;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

/**
 * Alertes acceptées : vocabulaire technique (orthographe, tous les cours) et exceptions par cours.
 * <ul>
 *   <li>{@code vocabulary.txt} : un mot par ligne (noms propres, bibliothèques, termes techniques absents du
 *   dictionnaire en-GB) ; comparé sans tenir compte de la casse ;</li>
 *   <li>{@code grammar-exceptions.txt} : {@code courseId | RULE_ID | texte visé | raison} ; vaut pour le cours et
 *   son examen, pour toutes les occurrences de ce texte avec cette règle.</li>
 * </ul>
 * Lignes vides et commentaires ({@code #}) ignorés.
 */
public final class GrammarExceptions {

    /** Exception déclarée pour un cours. */
    public record Entry(String courseId, String ruleId, String covered, String reason) {

        boolean matches(String course, GrammarCheck.Issue issue) {
            return courseId.equals(course) && ruleId.equals(issue.ruleId())
                    && covered.equals(normalise(issue.covered()));
        }
    }

    private final Set<String> vocabulary;
    private final List<Entry> entries;

    public GrammarExceptions(Set<String> vocabulary, List<Entry> entries) {
        this.vocabulary = vocabulary;
        this.entries = entries;
    }

    public static GrammarExceptions read(Path vocabularyFile, Path exceptionsFile) {
        Set<String> words = new TreeSet<>();
        for (String line : lines(vocabularyFile)) {
            words.add(line.toLowerCase(Locale.ROOT));
        }
        List<Entry> entries = new ArrayList<>();
        for (String line : lines(exceptionsFile)) {
            String[] parts = line.split("\\s*\\|\\s*", -1);
            if (parts.length != 4 || parts[0].isBlank() || parts[1].isBlank() || parts[2].isBlank()
                    || parts[3].isBlank()) {
                throw new IllegalArgumentException(exceptionsFile + ": expected 'courseId | RULE_ID | covered text "
                        + "| reason', got: " + line);
            }
            entries.add(new Entry(parts[0], parts[1], normalise(parts[2]), parts[3]));
        }
        return new GrammarExceptions(words, List.copyOf(entries));
    }

    private static List<String> lines(Path file) {
        try {
            return Files.readAllLines(file, StandardCharsets.UTF_8).stream().map(String::strip)
                    .filter(l -> !l.isEmpty() && !l.startsWith("#")).toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static String normalise(String text) {
        return text.strip().replaceAll("\\s+", " ");
    }

    public Set<String> vocabulary() {
        return vocabulary;
    }

    public List<Entry> entries() {
        return entries;
    }

    /** Alerte acceptée (mot du vocabulaire ou exception de ce cours) : renvoie ce qui l'accepte, sinon null. */
    public Object acceptedBy(String courseId, GrammarCheck.Issue issue) {
        if (issue.spelling() && vocabulary.contains(issue.covered().toLowerCase(Locale.ROOT))) {
            return issue.covered().toLowerCase(Locale.ROOT);
        }
        return entries.stream().filter(e -> e.matches(courseId, issue)).findFirst().orElse(null);
    }
}
