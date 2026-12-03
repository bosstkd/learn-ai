package com.learnai.flashcard;

import java.util.Locale;
import java.util.Optional;

/**
 * Auto-évaluation de l'apprenant après avoir retourné une carte, et note de qualité SM-2 (0 à 5) associée :
 * AGAIN = oubliée (1), HARD = retrouvée avec difficulté (3), GOOD = retrouvée après réflexion (4), EASY =
 * retrouvée sans effort (5). Une note inférieure à 3 est un échec : la carte recommence au début.
 */
public enum Rating {
    AGAIN(1), HARD(3), GOOD(4), EASY(5);

    private final int quality;

    Rating(int quality) {
        this.quality = quality;
    }

    public int quality() {
        return quality;
    }

    /** Lecture tolérante à la casse ; vide si la valeur est inconnue. */
    public static Optional<Rating> parse(String value) {
        if (value == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(valueOf(value.trim().toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
