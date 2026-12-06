package com.learnai.recall;

/** 409 : la question envoyée n'est plus une question de rappel de cette section (banque modifiée). */
public class StaleRecallQuestionException extends RuntimeException {

    public StaleRecallQuestionException() {
        super("This recall question is no longer current, please reload it.");
    }
}
