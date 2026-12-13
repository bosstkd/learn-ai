package com.learnai.quiz;

import com.learnai.error.CodedException;
import com.learnai.error.ErrorCode;

/** 404 : question inconnue, retirée, ou d'un cours que l'apprenant n'a pas validé. */
public class QuizQuestionNotFoundException extends CodedException {

    public QuizQuestionNotFoundException() {
        super(ErrorCode.REVIEW_QUIZ_QUESTION_NOT_FOUND);
    }
}
