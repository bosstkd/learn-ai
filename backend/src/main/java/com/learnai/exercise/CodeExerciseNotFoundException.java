package com.learnai.exercise;

import com.learnai.error.CodedException;
import com.learnai.error.ErrorCode;

/** 404 : le cours (accessible) n'a pas d'exercice de code. */
public class CodeExerciseNotFoundException extends CodedException {

    public CodeExerciseNotFoundException() {
        super(ErrorCode.CODE_EXERCISE_NOT_FOUND);
    }
}
