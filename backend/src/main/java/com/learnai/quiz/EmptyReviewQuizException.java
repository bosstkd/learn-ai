package com.learnai.quiz;

import com.learnai.error.CodedException;
import com.learnai.error.ErrorCode;

/** 404 : aucun cours validé (avec examen) dans la roadmap : pas de quiz mixte. */
public class EmptyReviewQuizException extends CodedException {

    public EmptyReviewQuizException() {
        super(ErrorCode.REVIEW_QUIZ_EMPTY);
    }
}
