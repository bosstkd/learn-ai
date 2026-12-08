package com.learnai.exam;

import com.learnai.error.CodedException;
import com.learnai.error.ErrorCode;

/** Question inconnue de la banque d'examen (administration) : 404. */
public class ExamQuestionNotFoundException extends CodedException {

    public ExamQuestionNotFoundException() {
        super(ErrorCode.EXAM_QUESTION_NOT_FOUND);
    }
}
