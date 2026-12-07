package com.learnai.exam;

import com.learnai.error.CodedException;
import com.learnai.error.ErrorCode;

/**
 * Administration de la banque : la question a changé depuis qu'elle a été affichée (autre administrateur, import
 * d'une nouvelle version du fichier) : 409, l'interface la recharge.
 */
public class StaleExamEditException extends CodedException {

    public static final String QUESTION = ErrorCode.EXAM_STALE_QUESTION.message();
    public static final String ITEM = ErrorCode.EXAM_STALE_REVIEW_ITEM.message();
    /** Story #30 : banque entière d'un cours. */
    /** Story #111 : banque de rappel modifiée depuis son affichage. */
    public static final String RECALL = ErrorCode.EXAM_STALE_RECALL.message();
    public static final String BANK = ErrorCode.EXAM_STALE_BANK.message();
    public static final String CONFLICT = ErrorCode.EXAM_STALE_CONFLICT.message();

    public StaleExamEditException(ErrorCode code) {
        super(code);
    }
}
