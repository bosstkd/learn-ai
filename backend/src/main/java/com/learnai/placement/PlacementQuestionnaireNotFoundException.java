package com.learnai.placement;

import com.learnai.error.CodedException;
import com.learnai.error.ErrorCode;

/** La roadmap demandée n'a pas de questionnaire de positionnement (404). */
public class PlacementQuestionnaireNotFoundException extends CodedException {

    public PlacementQuestionnaireNotFoundException() {
        super(ErrorCode.PLACEMENT_QUESTIONNAIRE_NOT_FOUND);
    }
}
