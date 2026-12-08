package com.learnai.progress;

import com.learnai.course.ReadingAnchor;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/**
 * Corps de {@code PUT /api/progress/{courseId}} : section ouverte par l'apprenant (numéro à partir de 1) et, story
 * #110, défilement dans cette section ({@code scroll}, pourcentage 0..100 de la hauteur de la section ; absent =
 * haut de la section). Story #112 : ANCRE de lecture ({@code block} index du bloc en haut de la fenêtre,
 * {@code blockKey} empreinte de son texte, {@code blockOffset} 0..100 % de la hauteur du bloc) : restaurée en
 * priorité, insensible à la largeur d'écran ; {@code scroll} reste le repli.
 */
public record SectionVisit(
        @NotNull(message = "Section is required.") @Min(value = 1, message = "Section must be at least 1.") Integer section,
        @Min(value = 0, message = "Scroll must be between 0 and 100.") @Max(value = 100, message = "Scroll must be between 0 and 100.") Integer scroll,
        @Min(value = 0, message = "Block must be between 0 and 10000.") @Max(value = 10000, message = "Block must be between 0 and 10000.") Integer block,
        @Pattern(regexp = "[0-9a-f]{8}", message = "Block key must be 8 hexadecimal digits.") String blockKey,
        @Min(value = 0, message = "Block offset must be between 0 and 100.") @Max(value = 100, message = "Block offset must be between 0 and 100.") Integer blockOffset) {

    /** Section ouverte, en haut. */
    public SectionVisit(Integer section) {
        this(section, null);
    }

    /** Section et défilement en pourcentage, sans ancre. */
    public SectionVisit(Integer section, Integer scroll) {
        this(section, scroll, null, null, null);
    }

    /** Ancre de lecture (null si {@code block} absent). */
    public ReadingAnchor anchor() {
        return ReadingAnchor.of(block, blockKey, blockOffset);
    }
}
