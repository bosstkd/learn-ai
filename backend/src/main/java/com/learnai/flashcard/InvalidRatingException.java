package com.learnai.flashcard;

/** 400 : auto-évaluation absente ou inconnue ({@code errors.rating}). */
public class InvalidRatingException extends RuntimeException {

    public static final String FIELD_MESSAGE = "Choose AGAIN, HARD, GOOD or EASY.";

    public InvalidRatingException() {
        super("Invalid rating.");
    }
}
