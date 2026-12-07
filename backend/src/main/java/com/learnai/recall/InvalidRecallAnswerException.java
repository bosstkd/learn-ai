package com.learnai.recall;

import com.learnai.error.CodedException;
import com.learnai.error.ErrorCode;
import com.learnai.error.FieldErrors;

/** 400 : réponse de rappel absente ou invalide ({@code errors.answer}, {@code errors.questionId(s)}). */
public class InvalidRecallAnswerException extends CodedException {

    private final String field;

    public InvalidRecallAnswerException(String field) {
        super(ErrorCode.RECALL_INVALID_ANSWER, FieldErrors.of(field, fieldCode(field)));
        this.field = field;
    }

    static ErrorCode fieldCode(String field) {
        return switch (field) {
            case "answer" -> ErrorCode.RECALL_ANSWER_REQUIRED;
            case "questionIds" -> ErrorCode.RECALL_SKIP_LIST_REQUIRED;
            default -> ErrorCode.UNKNOWN_QUESTION;
        };
    }

    public String getField() {
        return field;
    }
}
