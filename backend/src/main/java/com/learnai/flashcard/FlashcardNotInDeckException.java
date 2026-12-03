package com.learnai.flashcard;

/** 403 : la carte appartient à un cours que l'apprenant n'a pas encore validé. */
public class FlashcardNotInDeckException extends RuntimeException {

    public FlashcardNotInDeckException() {
        super("Validate this course to add its flashcards to your deck.");
    }
}
