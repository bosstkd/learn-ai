package com.learnai.quiz;

import com.learnai.error.CodedException;
import com.learnai.error.ErrorCode;
import com.learnai.error.FieldErrors;

/** 400 : réponse au quiz mixte absente ou invalide ({@code errors.answer} ou {@code errors.questionId}). */
public class InvalidQuizAnswerException extends CodedException {

    public InvalidQuizAnswerException(String field) {
        super(ErrorCode.REVIEW_QUIZ_INVALID_ANSWER, FieldErrors.of(field,
                field.equals("answer") ? ErrorCode.RECALL_ANSWER_REQUIRED : ErrorCode.UNKNOWN_QUESTION));
    }
}
