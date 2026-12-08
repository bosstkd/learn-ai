package com.learnai.recall;

import com.learnai.error.CodedException;
import com.learnai.error.ErrorCode;

/** 404 : aucune question de rappel n'est rattachée à cette section. */
public class RecallQuestionNotFoundException extends CodedException {

    public RecallQuestionNotFoundException() {
        super(ErrorCode.RECALL_QUESTION_NOT_FOUND);
    }
}
