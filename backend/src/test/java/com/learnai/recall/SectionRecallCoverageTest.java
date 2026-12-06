package com.learnai.recall;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Story #56 : CHAQUE section de chaque cours livré pose une question de rappel, donc a au moins une question
 * d'examen qui lui est rattachée ({@code section}). Ajouter/découper une section exige d'y rattacher une question.
 */
class SectionRecallCoverageTest {

    private static final Path COURSES = Path.of("src/main/resources/courses");
    private static final Path EXAMS = Path.of("src/main/resources/exams");

    @Test
    void everySectionOfEveryShippedCourseHasARecallQuestion() throws IOException {
        ObjectMapper json = new ObjectMapper();
        List<String> missing = new ArrayList<>();
        try (Stream<Path> files = Files.list(COURSES)) {
            for (Path md : files.filter(p -> p.toString().endsWith(".md")).sorted().toList()) {
                String courseId = md.getFileName().toString().replace(".md", "");
                int sections = (int) sectionHeadings(Files.readAllLines(md));
                Set<Integer> linked = new HashSet<>();
                JsonNode exam = json.readTree(EXAMS.resolve(courseId + ".json").toFile());
                exam.get("questions").forEach(q -> {
                    if (q.hasNonNull("section")) {
                        linked.add(q.get("section").asInt());
                    }
                });
                for (int i = 1; i <= sections; i++) {
                    if (!linked.contains(i)) {
                        missing.add(courseId + " section " + i);
                    }
                }
            }
        }
        assertThat(missing).as("sections without any recall question").isEmpty();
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
