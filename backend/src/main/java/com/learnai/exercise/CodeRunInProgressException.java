package com.learnai.exercise;

import com.learnai.error.CodedException;
import com.learnai.error.ErrorCode;

/** 429 : une exécution du même apprenant est déjà en cours (une seule à la fois par apprenant). */
public class CodeRunInProgressException extends CodedException {

    public CodeRunInProgressException() {
        super(ErrorCode.CODE_EXERCISE_RUN_IN_PROGRESS);
    }
}
