package com.learnai.placement;

import jakarta.validation.constraints.NotNull;
import java.util.Map;

/** Réponses au questionnaire : identifiant de question -> identifiant d'option choisie. */
public record PlacementRequest(@NotNull(message = "Answers are required.") Map<String, String> answers) {
}
