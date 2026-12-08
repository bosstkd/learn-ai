package com.learnai.exam;

import com.learnai.error.CodedException;
import com.learnai.error.ErrorCode;

/** Aucune correction à réafficher (story #113) : aucune tentative, ou tentative antérieure à l'enregistrement des réponses : 404. */
public class ExamCorrectionNotFoundException extends CodedException {

    public ExamCorrectionNotFoundException() {
        super(ErrorCode.EXAM_CORRECTION_NOT_FOUND);
    }
}
