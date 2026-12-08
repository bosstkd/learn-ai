package com.learnai.flashcard;

import com.learnai.error.CodedException;
import com.learnai.error.ErrorCode;

/** 403 : la carte appartient à un cours que l'apprenant n'a pas encore validé. */
public class FlashcardNotInDeckException extends CodedException {

    public FlashcardNotInDeckException() {
        super(ErrorCode.FLASHCARD_NOT_IN_DECK);
    }
}
