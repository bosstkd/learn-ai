package com.learnai.quiz;

import com.learnai.error.CodedException;
import com.learnai.error.ErrorCode;
import java.util.Map;

/** 404 : moins de {@link ReviewQuizPlan#MIN_VALIDATED_COURSES} cours validés (avec examen) : pas de quiz mixte. */
public class EmptyReviewQuizException extends CodedException {

    public EmptyReviewQuizException() {
        super(ErrorCode.REVIEW_QUIZ_EMPTY, Map.of("min", ReviewQuizPlan.MIN_VALIDATED_COURSES));
    }
}
