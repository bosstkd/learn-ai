package com.learnai.exam;

import java.util.Map;

/** Question proposée par un administrateur incohérente (règles des fichiers d'examen) : 400, détail par champ. */
public class InvalidExamQuestionException extends RuntimeException {

    private final Map<String, String> errors;

    public InvalidExamQuestionException(String field, String message) {
        super("Invalid exam question.");
        this.errors = Map.of(field, message);
    }

    public Map<String, String> getErrors() {
        return errors;
    }
}
