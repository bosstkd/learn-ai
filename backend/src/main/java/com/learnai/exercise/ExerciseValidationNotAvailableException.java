package com.learnai.exercise;

import com.learnai.error.CodedException;
import com.learnai.error.ErrorCode;

/** Story #251 : 409 {@code CODE_VALIDATION_NOT_AVAILABLE}, l'exercice n'a aucun test caché à faire passer. */
public class ExerciseValidationNotAvailableException extends CodedException {

    public ExerciseValidationNotAvailableException() {
        super(ErrorCode.CODE_VALIDATION_NOT_AVAILABLE);
    }
}
