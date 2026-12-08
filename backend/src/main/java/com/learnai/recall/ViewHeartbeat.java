package com.learnai.recall;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/** Story #138 : corps du battement d'onglet {@code PUT /api/courses/{courseId}/view} : section toujours affichée. */
public record ViewHeartbeat(
        @NotNull(message = "Section is required.") @Min(value = 1, message = "Section must be at least 1.")
        @Max(value = 10000, message = "Section must be at most 10000.") Integer section) {
}
