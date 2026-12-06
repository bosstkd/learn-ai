package com.learnai.recall;

/** 400 : réponse absente, trop longue ou option inconnue ({@code errors.answer}). */
public class InvalidRecallAnswerException extends RuntimeException {

    private final String field;

    public InvalidRecallAnswerException(String field) {
        super("Invalid recall answer.");
        this.field = field;
    }

    public String getField() {
        return field;
    }
}
