package com.learnai.exam;

import com.learnai.error.CodedException;
import com.learnai.error.ErrorCode;
import com.learnai.error.FieldErrors;
import java.util.Map;

/** Question proposée par un administrateur incohérente (règles des fichiers d'examen) : 400, détail par champ. */
public class InvalidExamQuestionException extends CodedException {

    public InvalidExamQuestionException(String field, ErrorCode detail) {
        this(field, detail, Map.of());
    }

    public InvalidExamQuestionException(String field, ErrorCode detail, Map<String, ?> params) {
        super(ErrorCode.EXAM_INVALID_QUESTION, FieldErrors.of(field, detail, params));
    }

    /** Message anglais par champ. */
    public Map<String, String> getErrors() {
        return fieldErrors().messages();
    }
}
