package com.learnai.exam;

import com.learnai.error.CodedException;
import com.learnai.error.ErrorCode;

/**
 * L'envoi ne correspond pas au dernier tirage de l'examen (examen rechargé dans un autre onglet, déjà corrigé ou
 * jamais chargé) : 409, l'interface recharge l'examen.
 */
public class StaleExamException extends CodedException {

    public StaleExamException() {
        super(ErrorCode.EXAM_STALE);
    }
}
