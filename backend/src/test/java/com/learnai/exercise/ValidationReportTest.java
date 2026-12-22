package com.learnai.exercise;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** Story #251 : seule la ligne signée par le jeton de la validation compte (pur). */
class ValidationReportTest {

    private static final String TOKEN = "ab".repeat(32);
    private static final String RESULT = " {\"load\":\"PASSED\",\"tests\":[\"PASSED\",\"ASSERTION\"]}";

    @Test
    void theSignedLineIsReadEvenAmongOtherOutput() {
        Optional<ValidationReport> report = ValidationReport.parse("noise\n" + ValidationReport.MARKER + " " + TOKEN
                + RESULT + "\nafter\n", TOKEN, 2);
        assertThat(report).contains(new ValidationReport("PASSED", List.of("PASSED", "ASSERTION")));
    }

    @Test
    void storyThreeHundredFiftyOneTheMeasuredLibraryLoadTimeDoesNotChangeTheResult() {
        String line = ValidationReport.MARKER + " " + TOKEN
                + " {\"load\":\"PASSED\",\"tests\":[\"PASSED\",\"ASSERTION\"],\"libraryLoadMs\":3120}\n";
        assertThat(ValidationReport.parse(line, TOKEN, 2))
                .contains(new ValidationReport("PASSED", List.of("PASSED", "ASSERTION")));
    }

    @Test
    void anyOtherOutputIsIgnored() {
        String all = " {\"load\":\"PASSED\",\"tests\":[\"PASSED\",\"PASSED\"]}";
        assertThat(ValidationReport.parse(ValidationReport.MARKER + all, TOKEN, 2)).isEmpty();
        assertThat(ValidationReport.parse(ValidationReport.MARKER + " " + "cd".repeat(32) + all, TOKEN, 2)).isEmpty();
        assertThat(ValidationReport.parse("x " + ValidationReport.MARKER + " " + TOKEN + all, TOKEN, 2)).isEmpty();
        assertThat(ValidationReport.parse(ValidationReport.MARKER + " " + TOKEN + all + "\n"
                + ValidationReport.MARKER + " " + TOKEN + RESULT, TOKEN, 2)).isEmpty();
        assertThat(ValidationReport.parse(ValidationReport.MARKER + " " + TOKEN + all, TOKEN, 3)).isEmpty();
        assertThat(ValidationReport.parse(ValidationReport.MARKER + " " + TOKEN
                + " {\"load\":\"PASSED\",\"tests\":[\"PASSED\",\"OK\"]}", TOKEN, 2)).isEmpty();
        assertThat(ValidationReport.parse(ValidationReport.MARKER + " " + TOKEN + " not json", TOKEN, 2)).isEmpty();
        assertThat(ValidationReport.parse(ValidationReport.MARKER + " " + TOKEN + all, "", 2)).isEmpty();
        assertThat(ValidationReport.parse(null, TOKEN, 2)).isEmpty();
    }

    @Test
    void withoutASignedLineTheContainerOutcomeAppliesToEveryTest() {
        PythonRunOutcome timeout = new PythonRunOutcome("TIMEOUT", null, "", "", false, false, 1);
        PythonRunOutcome ok = new PythonRunOutcome("OK", 0, "", "", false, false, 1);
        assertThat(ExerciseValidationService.statusesOf(timeout, Optional.empty(), 2)).containsExactly("TIMEOUT", "TIMEOUT");
        assertThat(ExerciseValidationService.statusesOf(ok, Optional.empty(), 1)).containsExactly("INTERRUPTED");
        assertThat(ExerciseValidationService.overall(Optional.empty(), ok, List.of("INTERRUPTED"))).isEqualTo("INTERRUPTED");
        assertThat(ExerciseValidationService.overall(Optional.of(new ValidationReport("PASSED", List.of("PASSED"))), ok,
                List.of("PASSED"))).isEqualTo("PASSED");
        assertThat(ExerciseValidationService.overall(Optional.of(new ValidationReport("EXCEPTION", List.of("EXCEPTION"))),
                ok, List.of("EXCEPTION"))).isEqualTo("LOAD_ERROR");
        assertThat(ExerciseValidationService.newToken()).matches("[0-9a-f]{64}")
                .isNotEqualTo(ExerciseValidationService.newToken());
    }
}
