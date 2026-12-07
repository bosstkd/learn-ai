package com.learnai.error;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Test;

class ErrorCodeTest {

    @Test
    void parametersAreReplacedByName() {
        assertThat(ErrorCode.EXAM_SHORT_ANSWER_TOO_LONG.parameters()).containsExactly("max");
        assertThat(ErrorCode.EXAM_SHORT_ANSWER_TOO_LONG.format(Map.of("max", 200)))
                .isEqualTo("Your answer is too long (200 characters at most).");
        assertThat(ErrorCode.CONTENT_ENGLISH_REQUIRED.format(Map.of("detail", "a $1 \\ b")))
                .isEqualTo("A published course only accepts correct English: a $1 \\ b");
        assertThat(ErrorCode.EXAM_NOT_FOUND.format(Map.of())).isEqualTo("Exam not found.");
    }

    @Test
    void codesAreUpperSnakeCaseAndMessagesAreNeverEmpty() {
        for (ErrorCode code : ErrorCode.values()) {
            assertThat(code.name()).matches("[A-Z][A-Z0-9_]*");
            assertThat(code.message()).isNotBlank();
        }
        for (SuccessCode code : SuccessCode.values()) {
            assertThat(code.message()).isNotBlank();
        }
    }

    @Test
    void fieldErrorsKeepTheEnglishMessageAndTheCode() {
        FieldErrors errors = new FieldErrors().put("q1", ErrorCode.EXAM_SHORT_ANSWER_TOO_LONG, Map.of("max", 3))
                .put("q2", ErrorCode.UNKNOWN_QUESTION);
        assertThat(errors.messages()).containsEntry("q1", "Your answer is too long (3 characters at most).")
                .containsEntry("q2", "Unknown question.");
        assertThat(errors.codes()).containsEntry("q1", "EXAM_SHORT_ANSWER_TOO_LONG");
        assertThat(errors.params()).containsOnlyKeys("q1");
    }
}
