package com.learnai.content;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Les flashcards rédigées passent le même contrôle que les cours et les examens. */
class CourseTextsTest {

    @Test
    void authoredFlashcardsAreChecked(@TempDir Path dir) throws Exception {
        Files.createDirectories(dir.resolve("courses"));
        Files.createDirectories(dir.resolve("flashcards"));
        Files.writeString(dir.resolve("courses/demo.md"), "## Intro\n\nA short text.\n");
        Files.writeString(dir.resolve("flashcards/demo.json"), """
                {"courseId": "demo", "cards": [{"id": "a", "front": "What does `len` return?", "back": "The size"}]}
                """);
        assertThat(CourseTexts.of(dir, "demo")).extracting(CourseTexts.Text::origin)
                .containsExactly("course", "flashcard a/front", "flashcard a/back");
        assertThat(CourseTexts.of(dir, "demo").get(1).annotated().getPlainText()).isEqualTo("What does 0 return?");
    }

    /** Story #110 : la banque de rappel de fin de section aussi (énoncé, options, explication). */
    @Test
    void recallQuestionsAreChecked(@TempDir Path dir) throws Exception {
        Files.createDirectories(dir.resolve("courses"));
        Files.createDirectories(dir.resolve("recall"));
        Files.writeString(dir.resolve("courses/demo.md"), "## Intro\n\nA short text.\n");
        Files.writeString(dir.resolve("recall/demo.json"), """
                {"courseId": "demo", "questions": [{"id": "s1-a", "section": 1, "prompt": "What does `len` return?",
                  "options": [{"id": "a", "label": "The size"}, {"id": "b", "label": "The type"}],
                  "correctOptionId": "a", "explanation": "It counts the items."}]}
                """);
        assertThat(CourseTexts.of(dir, "demo")).extracting(CourseTexts.Text::origin)
                .containsExactly("course", "recall s1-a/prompt", "recall s1-a/explanation", "recall s1-a/option a",
                        "recall s1-a/option b");
    }
}
