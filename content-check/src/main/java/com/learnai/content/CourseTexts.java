package com.learnai.content;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.languagetool.markup.AnnotatedText;

/**
 * Textes rédigés à contrôler : chaque cours ({@code courses/<courseId>.md}) et, pour son examen
 * ({@code exams/<courseId>.json}), chaque énoncé, option et explication, et pour ses flashcards rédigées
 * ({@code flashcards/<courseId>.json}, facultatif) chaque recto, verso et explication, et pour sa banque de
 * RAPPEL de fin de section ({@code recall/<courseId>.json}, story #110) chaque énoncé, option et explication (fragments analysés
 * séparément).
 */
public final class CourseTexts {

    /** Texte d'un cours : {@code origin} situe le texte (« course », « exam why/prompt »...). */
    public record Text(String courseId, String origin, String source, AnnotatedText annotated) {
    }

    private CourseTexts() {
    }

    /** Dossier des contenus : propriété {@code learnai.content.dir} (pom), sinon ../backend/src/main/resources. */
    public static Path contentDir() {
        return Path.of(System.getProperty("learnai.content.dir", "../backend/src/main/resources"));
    }

    /** Identifiants des cours rédigés (fichiers .md), triés. */
    public static List<String> courseIds(Path contentDir) {
        try (Stream<Path> files = Files.list(contentDir.resolve("courses"))) {
            return files.map(p -> p.getFileName().toString()).filter(n -> n.endsWith(".md"))
                    .map(n -> n.substring(0, n.length() - ".md".length())).sorted().toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Tous les textes d'un cours et de son examen (examen absent = cours seul). */
    public static List<Text> of(Path contentDir, String courseId) {
        List<Text> texts = new ArrayList<>();
        try {
            String course = Files.readString(contentDir.resolve("courses").resolve(courseId + ".md"),
                    StandardCharsets.UTF_8).replace("\r\n", "\n");
            texts.add(new Text(courseId, "course", course, MarkdownProse.of(course)));
            Path exam = contentDir.resolve("exams").resolve(courseId + ".json");
            if (Files.exists(exam)) {
                for (JsonNode q : new ObjectMapper().readTree(exam.toFile()).path("questions")) {
                    String id = q.path("id").asText();
                    fragment(texts, courseId, "exam " + id + "/prompt", q.path("prompt").asText());
                    fragment(texts, courseId, "exam " + id + "/explanation", q.path("explanation").asText());
                    for (JsonNode o : q.path("options")) {
                        fragment(texts, courseId, "exam " + id + "/option " + o.path("id").asText(),
                                o.path("label").asText());
                    }
                }
            }
            Path recall = contentDir.resolve("recall").resolve(courseId + ".json");
            if (Files.exists(recall)) {
                for (JsonNode q : new ObjectMapper().readTree(recall.toFile()).path("questions")) {
                    String id = q.path("id").asText();
                    fragment(texts, courseId, "recall " + id + "/prompt", q.path("prompt").asText());
                    fragment(texts, courseId, "recall " + id + "/explanation", q.path("explanation").asText());
                    for (JsonNode o : q.path("options")) {
                        fragment(texts, courseId, "recall " + id + "/option " + o.path("id").asText(),
                                o.path("label").asText());
                    }
                }
            }
            Path flashcards = contentDir.resolve("flashcards").resolve(courseId + ".json");
            if (Files.exists(flashcards)) {
                for (JsonNode card : new ObjectMapper().readTree(flashcards.toFile()).path("cards")) {
                    String id = card.path("id").asText();
                    fragment(texts, courseId, "flashcard " + id + "/front", card.path("front").asText());
                    fragment(texts, courseId, "flashcard " + id + "/back", card.path("back").asText());
                    fragment(texts, courseId, "flashcard " + id + "/explanation", card.path("explanation").asText());
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return texts;
    }

    private static void fragment(List<Text> texts, String courseId, String origin, String text) {
        if (!text.isBlank()) {
            texts.add(new Text(courseId, origin, text, MarkdownProse.inlineText(text)));
        }
    }
}
