package com.learnai.progress;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/**
 * Corps de {@code PUT /api/progress/{courseId}} : section ouverte par l'apprenant (numéro à partir de 1) et, story
 * #110, défilement dans cette section ({@code scroll}, pourcentage 0..100 de la hauteur de la section ; absent =
 * haut de la section).
 */
public record SectionVisit(
        @NotNull(message = "Section is required.") @Min(value = 1, message = "Section must be at least 1.") Integer section,
        @Min(value = 0, message = "Scroll must be between 0 and 100.") @Max(value = 100, message = "Scroll must be between 0 and 100.") Integer scroll) {

    /** Section ouverte, en haut. */
    public SectionVisit(Integer section) {
        this(section, null);
    }
}
