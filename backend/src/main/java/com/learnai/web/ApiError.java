package com.learnai.web;

import java.util.Map;

/** Format d'erreur commun de l'API : message global + erreurs par champ. */
public record ApiError(String message, Map<String, String> errors) {
}
