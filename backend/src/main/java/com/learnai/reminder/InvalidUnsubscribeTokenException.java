package com.learnai.reminder;

import com.learnai.error.CodedException;
import com.learnai.error.ErrorCode;

/** Story #146 : lien de désinscription inconnu ou altéré (400, errors.token). */
public class InvalidUnsubscribeTokenException extends CodedException {

    public InvalidUnsubscribeTokenException() {
        super(ErrorCode.REVIEW_REMINDER_UNSUBSCRIBE_INVALID);
    }
}
