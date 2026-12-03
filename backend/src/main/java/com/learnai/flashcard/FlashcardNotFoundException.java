package com.learnai.flashcard;

/** 404 : flashcard inconnue. */
public class FlashcardNotFoundException extends RuntimeException {

    public FlashcardNotFoundException() {
        super("Flashcard not found.");
    }
}
