package com.learnai.flashcard;

import com.learnai.error.CodedException;
import com.learnai.error.ErrorCode;

/** 400 : auto-évaluation absente ou inconnue ({@code errors.rating}). */
public class InvalidRatingException extends CodedException {

    public static final String FIELD_MESSAGE = ErrorCode.FLASHCARD_RATING_CHOICES.message();

    public InvalidRatingException() {
        super(ErrorCode.FLASHCARD_INVALID_RATING);
    }
}
