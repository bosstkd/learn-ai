package com.learnai.progress;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/** Corps de {@code PUT /api/progress/{courseId}} : section ouverte par l'apprenant (numéro à partir de 1). */
public record SectionVisit(@NotNull(message = "Section is required.") @Min(value = 1, message = "Section must be at least 1.") Integer section) {
}
