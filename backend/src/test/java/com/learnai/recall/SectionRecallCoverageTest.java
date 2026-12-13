package com.learnai.recall;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Story #56 : CHAQUE section de chaque cours livré pose une question de rappel. Story #110 : les questions viennent
 * de la banque de RAPPEL ({@code recall/<courseId>.json}), séparée de l'examen : chaque section a au moins une
 * question de rappel rattachée ({@code section}) qui existe dans le cours, aucune question de rappel ne reprend un
 * énoncé de l'examen, et toute section a une question à choix et une affirmation vrai/faux (le rappel varie d'une
 * visite à l'autre).
 */
class SectionRecallCoverageTest {

    private static final Path COURSES = Path.of("src/main/resources/courses");
    private static final Path EXAMS = Path.of("src/main/resources/exams");
    private static final Path RECALL = Path.of("src/main/resources/recall");
    private final ObjectMapper json = new ObjectMapper();

    private List<String> courseIds() throws IOException {
        try (Stream<Path> files = Files.list(COURSES)) {
            return files.map(p -> p.getFileName().toString()).filter(n -> n.endsWith(".md"))
                    .map(n -> n.replace(".md", "")).sorted().toList();
        }
    }

    @Test
    void everySectionOfEveryShippedCourseHasRecallQuestionsOfItsOwn() throws IOException {
        List<String> missing = new ArrayList<>();
        for (String courseId : courseIds()) {
            int sections = (int) sectionHeadings(Files.readAllLines(COURSES.resolve(courseId + ".md")));
            Path file = RECALL.resolve(courseId + ".json");
            if (!Files.exists(file)) {
                missing.add(courseId + ": no recall bank");
                continue;
            }
            Map<Integer, Set<String>> types = new HashMap<>();
            for (JsonNode q : json.readTree(file.toFile()).get("questions")) {
                int section = q.path("section").asInt(0);
                if (section < 1 || section > sections) {
                    missing.add(courseId + ":" + q.path("id").asText() + " links to a missing section " + section);
                }
                types.computeIfAbsent(section, k -> new HashSet<>()).add(q.path("type").asText("CHOICE"));
            }
            for (int i = 1; i <= sections; i++) {
                Set<String> found = types.getOrDefault(i, Set.of());
                if (!found.contains("CHOICE") || !found.contains("TRUE_FALSE")) {
                    missing.add(courseId + " section " + i + " (has " + found + ")");
                }
            }
        }
        assertThat(missing).as("sections without a choice AND a true/false recall question").isEmpty();
    }

    @Test
    void theRecallBankNeverRepeatsAnExamQuestion() throws IOException {
        List<String> repeated = new ArrayList<>();
        int recallQuestions = 0;
        for (String courseId : courseIds()) {
            Set<String> examPrompts = new HashSet<>();
            Set<String> examIds = new HashSet<>();
            json.readTree(EXAMS.resolve(courseId + ".json").toFile()).get("questions").forEach(q -> {
                examPrompts.add(normalized(q.get("prompt").asText()));
                examIds.add(q.get("id").asText());
            });
            for (JsonNode q : json.readTree(RECALL.resolve(courseId + ".json").toFile()).get("questions")) {
                recallQuestions++;
                if (examPrompts.contains(normalized(q.get("prompt").asText()))) {
                    repeated.add(courseId + ":" + q.get("id").asText());
                }
            }
            // Les questions ajoutées pour le rappel (story #56) ont quitté l'examen ; story #57 : banque de 15.
            assertThat(examIds).as(courseId + " exam bank").hasSize(15);
        }
        assertThat(repeated).isEmpty();
        assertThat(recallQuestions).as("two recall questions per section of the 25 courses").isGreaterThanOrEqualTo(2 * 96);
    }

    @Test
    void recallFilesBelongToShippedCourses() throws IOException {
        List<String> courses = courseIds();
        try (Stream<Path> files = Files.list(RECALL)) {
            files.map(p -> p.getFileName().toString().replace(".json", ""))
                    .forEach(id -> assertThat(courses).as("recall bank of an unknown course").contains(id));
        }
    }

    /** Même contrôle de langue que les cours et les examens ({@code EnglishText}, exceptions du cours). */
    @Test
    void everyRecallBankIsInEnglish() throws IOException {
        for (String courseId : courseIds()) {
            StringBuilder text = new StringBuilder();
            for (JsonNode q : json.readTree(RECALL.resolve(courseId + ".json").toFile()).get("questions")) {
                text.append(q.get("prompt").asText()).append('\n').append(q.get("explanation").asText()).append('\n');
                q.path("options").forEach(o -> text.append(o.get("label").asText()).append('\n'));
            }
            assertThat(com.learnai.course.EnglishText.problems(text.toString(),
                    com.learnai.course.EnglishText.exceptionsFor(courseId))).as("recall bank of " + courseId).isEmpty();
        }
    }

    private static String normalized(String prompt) {
        return prompt.strip().replaceAll("\\s+", " ").toLowerCase(java.util.Locale.ROOT);
    }

    /** Titres {@code ## } hors blocs de code (même découpage que {@code CourseMarkdown.split}). */
    private static long sectionHeadings(List<String> lines) {
        boolean code = false;
        long count = 0;
        for (String line : lines) {
            if (line.startsWith("```")) {
                code = !code;
            } else if (!code && line.startsWith("## ")) {
                count++;
            }
        }
        return count;
    }
}
