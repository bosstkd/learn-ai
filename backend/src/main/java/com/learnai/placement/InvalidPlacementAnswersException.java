package com.learnai.placement;

import com.learnai.error.CodedException;
import com.learnai.error.ErrorCode;
import com.learnai.error.FieldErrors;
import java.util.Map;

/** 400 : réponses du questionnaire incomplètes ou invalides ({@code errors} par question, codées). */
public class InvalidPlacementAnswersException extends CodedException {

    public InvalidPlacementAnswersException(FieldErrors errors) {
        super(ErrorCode.PLACEMENT_INVALID_ANSWERS, errors);
    }

    /** Message anglais de chaque question en défaut. */
    public Map<String, String> getErrors() {
        return fieldErrors().messages();
    }
}
