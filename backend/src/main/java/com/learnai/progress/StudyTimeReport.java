package com.learnai.progress;

import com.learnai.activity.StudyTime;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/**
 * Corps de {@code POST /api/progress/{courseId}/time} (story #63) : secondes de lecture ACTIVE de la section
 * {@code section} depuis la déclaration précédente (1..{@link StudyTime#MAX_REPORT_SECONDS}).
 */
public record StudyTimeReport(
        @NotNull(message = "Section is required.") @Min(value = 1, message = "Section must be at least 1.") Integer section,
        @NotNull(message = "Seconds are required.") @Min(value = 1, message = "Seconds must be between 1 and 300.")
        @Max(value = StudyTime.MAX_REPORT_SECONDS, message = "Seconds must be between 1 and 300.") Integer seconds) {
}
