package com.learnai.quiz;

import com.learnai.error.CodedException;
import com.learnai.error.ErrorCode;

/** Story #48 : 409 : réponse à un quiz qui n'est plus celui de la semaine (ou question retirée de la banque). */
public class WeeklyQuizStaleException extends CodedException {

    public WeeklyQuizStaleException() {
        super(ErrorCode.WEEKLY_QUIZ_STALE);
    }
}
