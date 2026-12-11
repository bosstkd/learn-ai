package com.learnai.exercise;

import com.learnai.error.CodedException;
import com.learnai.error.ErrorCode;
import com.learnai.error.FieldErrors;

/** 400 : code vide ou trop long ({@code errors.code}). */
public class InvalidCodeSubmissionException extends CodedException {

    public InvalidCodeSubmissionException(FieldErrors errors) {
        super(ErrorCode.CODE_EXERCISE_INVALID, errors);
    }
}
