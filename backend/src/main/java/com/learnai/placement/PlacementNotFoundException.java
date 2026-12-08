package com.learnai.placement;

import com.learnai.error.CodedException;
import com.learnai.error.ErrorCode;

/** L'apprenant n'a pas encore répondu au questionnaire de positionnement (404). */
public class PlacementNotFoundException extends CodedException {

    public PlacementNotFoundException() {
        super(ErrorCode.PLACEMENT_NOT_FOUND);
    }
}
