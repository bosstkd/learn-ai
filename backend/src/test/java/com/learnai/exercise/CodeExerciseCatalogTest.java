package com.learnai.exercise;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.course.EnglishText;
import com.learnai.i18n.LocalizedText;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Exercices de code (story #61) : fichiers livrés valides, règles de validation, meilleur score. */
class CodeExerciseCatalogTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    private static CodeExercise exercise(String id, List<CodeExercise.Test> tests) {
        return new CodeExercise("python-basics", id, LocalizedText.of("Title", null), LocalizedText.of("Prompt", null),
                "def f():\n    pass\n", "def f():\n    return 1\n", tests);
    }

    @Test
    void theShippedExercisesAreValidBilingualAndInEnglish() {
        CodeExerciseCatalog catalog = new CodeExerciseCatalog("classpath*:exercises/*.json", JSON);
        assertThat(catalog.all()).extracting(CodeExercise::courseId)
                .containsExactly("python-basics", "python-data-structures", "python-oop-and-modules");
        for (CodeExercise exercise : catalog.all()) {
            assertThat(exercise.problems()).isEmpty();
            assertThat(exercise.title().fr()).as("French title of " + exercise.courseId()).isNotBlank();
            assertThat(exercise.prompt().fr()).as("French prompt of " + exercise.courseId()).isNotBlank();
            assertThat(exercise.tests()).hasSizeGreaterThanOrEqualTo(3);
            assertThat(EnglishText.issues(exercise.courseId(), "exercise title", exercise.title().en(), true)).isEmpty();
            assertThat(EnglishText.issues(exercise.courseId(), "exercise prompt", exercise.prompt().en(), false))
                    .isEmpty();
            for (CodeExercise.Test test : exercise.tests()) {
                assertThat(EnglishText.issues(exercise.courseId(), "exercise test", test.name(), true)).isEmpty();
            }
        }
    }

    @Test
    void invalidExercisesAreRefused() {
        assertThat(exercise("Bad Id", List.of(new CodeExercise.Test("t", "assert True"))).problems())
                .contains("id must be a slug");
        assertThat(exercise("ok", List.of()).problems()).contains("an exercise has 1 to 20 tests");
        assertThat(exercise("ok", List.of(new CodeExercise.Test("same", "assert 1"),
                new CodeExercise.Test("Same", "assert 2"))).problems()).contains("duplicate test name: Same");
        assertThat(exercise("ok", List.of(new CodeExercise.Test("t", " "))).problems()).contains("test t is required");
        assertThat(exercise("ok", List.of(new CodeExercise.Test("t", "x".repeat(CodeExercise.MAX_CODE_LENGTH + 1))))
                .problems()).contains("test t is longer than 20000 characters");
        assertThatThrownBy(() -> new CodeExerciseCatalog(List.of(exercise("ok", List.of()))))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new CodeExerciseCatalog(List.of(
                exercise("a", List.of(new CodeExercise.Test("t", "assert 1"))),
                exercise("b", List.of(new CodeExercise.Test("t", "assert 1"))))))
                .hasMessageContaining("Two code exercises");
    }

    @Test
    void aMissingFieldOfTheFileIsRefused() throws Exception {
        CodeExercise parsed = CodeExerciseCatalog.parse(JSON.readTree("{\"courseId\": \"python-basics\", \"id\": \"x\","
                + " \"title\": \"T\", \"prompt\": \"P\", \"tests\": [{\"name\": \"t\", \"code\": \"assert 1\"}]}"));
        assertThat(parsed.problems()).contains("starterCode is required", "solution is required");
    }

    @Test
    void theBestScoreIsKeptAndTheLastCodeRemembered() {
        Instant t1 = Instant.parse("2026-12-01T10:00:00Z");
        Instant t2 = t1.plusSeconds(60);
        CodeExerciseResult first = CodeExerciseResult.next(null, "u", "c", "e", 3, 5, "a", t1);
        assertThat(first.bestPassed()).isEqualTo(3);
        assertThat(first.runs()).isEqualTo(1);
        CodeExerciseResult worse = CodeExerciseResult.next(first, "u", "c", "e", 1, 5, "b", t2);
        assertThat(worse.bestPassed()).isEqualTo(3);
        assertThat(worse.bestAt()).isEqualTo(t1);
        assertThat(worse.lastPassed()).isEqualTo(1);
        assertThat(worse.lastCode()).isEqualTo("b");
        assertThat(worse.runs()).isEqualTo(2);
        CodeExerciseResult better = CodeExerciseResult.next(worse, "u", "c", "e", 5, 5, "c", t2);
        assertThat(better.bestPassed()).isEqualTo(5);
        // un autre exercice pour ce cours repart de zéro
        CodeExerciseResult other = CodeExerciseResult.next(better, "u", "c", "other", 0, 4, "d", t2);
        assertThat(other.bestPassed()).isZero();
        assertThat(other.bestTotal()).isEqualTo(4);
        assertThat(other.runs()).isEqualTo(1);
    }

    @Test
    void theTimeLimitCannotExceedTenSeconds() {
        assertThatThrownBy(() -> new CodeExerciseService(null, CodeRunner.UNAVAILABLE, null, null, null, null,
                java.time.Duration.ofSeconds(11), 4)).isInstanceOf(IllegalArgumentException.class);
        assertThat(CodeExerciseService.MAX_TIMEOUT).hasSeconds(10);
    }
}
