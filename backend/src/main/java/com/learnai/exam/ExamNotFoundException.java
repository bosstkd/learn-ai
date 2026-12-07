package com.learnai.exam;

import com.learnai.error.CodedException;
import com.learnai.error.ErrorCode;

/** Le cours existe et est accessible mais n'a pas (encore) d'examen : 404. */
public class ExamNotFoundException extends CodedException {

    public ExamNotFoundException() {
        super(ErrorCode.EXAM_NOT_FOUND);
    }
}
