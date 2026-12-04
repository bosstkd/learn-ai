package com.learnai.exam;

import java.util.Map;

/** Réponses incomplètes ou inconnues : 400, {@code errors} = {questionId: message}. */
public class InvalidExamAnswersException extends RuntimeException {

    private final Map<String, String> errors;

    public InvalidExamAnswersException(Map<String, String> errors) {
        super("Invalid exam answers.");
        this.errors = errors;
    }

    public Map<String, String> getErrors() {
        return errors;
    }
}
