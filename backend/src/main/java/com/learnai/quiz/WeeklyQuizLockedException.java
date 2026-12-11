package com.learnai.quiz;

import com.learnai.error.CodedException;
import com.learnai.error.ErrorCode;
import java.util.Map;

/** Story #48 : 404 : moins de {@link WeeklyQuizPlan#MIN_MODULES} modules validés (avec examen) : pas de quiz hebdomadaire. */
public class WeeklyQuizLockedException extends CodedException {

    public WeeklyQuizLockedException() {
        super(ErrorCode.WEEKLY_QUIZ_LOCKED, Map.of("min", WeeklyQuizPlan.MIN_MODULES));
    }
}
