package com.learnai.placement;

import java.util.LinkedHashMap;
import java.util.Map;

/** Réponses incomplètes ou invalides (400) ; {@code errors} : identifiant de question -> message. */
public class InvalidPlacementAnswersException extends RuntimeException {

    private final transient Map<String, String> errors;

    public InvalidPlacementAnswersException(Map<String, String> errors) {
        super("Invalid placement answers.");
        this.errors = new LinkedHashMap<>(errors);
    }

    public Map<String, String> getErrors() {
        return errors;
    }
}
