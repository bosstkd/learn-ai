package com.learnai.exam;

import com.learnai.error.CodedException;
import com.learnai.error.ErrorCode;

/** Élément de relecture inconnu (ou déjà confirmé dans le registre) : 404. */
public class ExpertItemNotFoundException extends CodedException {

    public ExpertItemNotFoundException() {
        super(ErrorCode.EXAM_REVIEW_ITEM_NOT_FOUND);
    }
}
