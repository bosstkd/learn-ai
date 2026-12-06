package com.learnai.recall;

/** 404 : aucune question de rappel n'est rattachée à cette section. */
public class RecallQuestionNotFoundException extends RuntimeException {

    public RecallQuestionNotFoundException() {
        super("No recall question for this section.");
    }
}
