package com.learnai.recall;

import com.learnai.error.CodedException;
import com.learnai.error.ErrorCode;

/** 409 : la question envoyée n'est plus une question de rappel de cette section (banque modifiée). */
public class StaleRecallQuestionException extends CodedException {

    public StaleRecallQuestionException() {
        super(ErrorCode.RECALL_STALE);
    }
}
