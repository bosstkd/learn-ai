package com.learnai.runner;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import org.junit.jupiter.api.Test;

class RunStatusTest {
    @Test
    void theStableCodesAreExactlyThoseOfTheStory() {
        assertThat(Arrays.stream(RunStatus.values()).map(Enum::name)).containsExactly("OK", "SYNTAX_ERROR",
                "RUNTIME_ERROR", "TIMEOUT", "MEMORY_LIMIT", "OUTPUT_TRUNCATED", "RUNNER_BUSY", "RUNNER_UNAVAILABLE");
    }

    @Test
    void exitCodesAreMappedWithTimeoutThenMemoryThenTruncationFirst() {
        assertThat(RunStatus.classify(false, 0, false)).isEqualTo(RunStatus.OK);
        assertThat(RunStatus.classify(false, 3, false)).isEqualTo(RunStatus.SYNTAX_ERROR);
        assertThat(RunStatus.classify(false, 1, false)).isEqualTo(RunStatus.RUNTIME_ERROR);
        assertThat(RunStatus.classify(false, 2, false)).isEqualTo(RunStatus.RUNTIME_ERROR);
        assertThat(RunStatus.classify(false, 137, false)).isEqualTo(RunStatus.MEMORY_LIMIT);
        assertThat(RunStatus.classify(false, 4, false)).isEqualTo(RunStatus.MEMORY_LIMIT);
        assertThat(RunStatus.classify(false, 0, true)).isEqualTo(RunStatus.OUTPUT_TRUNCATED);
        assertThat(RunStatus.classify(false, 1, true)).isEqualTo(RunStatus.OUTPUT_TRUNCATED);
        assertThat(RunStatus.classify(false, 137, true)).isEqualTo(RunStatus.MEMORY_LIMIT);
        assertThat(RunStatus.classify(true, -1, true)).isEqualTo(RunStatus.TIMEOUT);
    }
}
