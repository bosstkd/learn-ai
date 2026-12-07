package com.learnai.exam;

import com.learnai.error.CodedException;
import com.learnai.error.ErrorCode;
import com.learnai.error.FieldErrors;
import java.util.Map;

/** 400 : réponses d'examen incomplètes ou invalides ({@code errors} par question, codées). */
public class InvalidExamAnswersException extends CodedException {

    public InvalidExamAnswersException(FieldErrors errors) {
        super(ErrorCode.EXAM_INVALID_ANSWERS, errors);
    }

    /** Message anglais de chaque question en défaut. */
    public Map<String, String> getErrors() {
        return fieldErrors().messages();
    }
}
