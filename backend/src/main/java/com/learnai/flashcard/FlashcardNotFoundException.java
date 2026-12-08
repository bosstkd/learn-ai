package com.learnai.flashcard;

import com.learnai.error.CodedException;
import com.learnai.error.ErrorCode;

/** 404 : flashcard inconnue. */
public class FlashcardNotFoundException extends CodedException {

    public FlashcardNotFoundException() {
        super(ErrorCode.FLASHCARD_NOT_FOUND);
    }
}
