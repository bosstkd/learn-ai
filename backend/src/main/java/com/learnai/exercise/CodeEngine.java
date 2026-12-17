package com.learnai.exercise;

import java.util.Locale;

/**
 * Story #263 : moteur(s) d'exécution du code des apprenants ({@code app.code-engine}, env {@code CODE_ENGINE}).
 * <ul>
 *   <li>{@link #AUTO} (défaut, DevPilot) : runner-service s'il peut exécuter, sinon le bac à sable (environnement sans
 *       socket Docker) ;</li>
 *   <li>{@link #RUNNER} (recette, {@code docker-compose.yml}) : runner-service SEUL, pour « Run », « Validate » ET
 *       l'exercice noté : un seul moteur ; s'il ne peut pas exécuter => 503, jamais de repli silencieux.</li>
 * </ul>
 * Valeur inconnue => démarrage refusé.
 */
public enum CodeEngine {
    AUTO,
    RUNNER;

    /** Mode d'après la configuration (vide = AUTO) ; valeur inconnue => IllegalArgumentException. Pur. */
    public static CodeEngine parse(String value) {
        if (value == null || value.isBlank()) {
            return AUTO;
        }
        return switch (value.trim().toLowerCase(Locale.ROOT)) {
            case "auto" -> AUTO;
            case "runner" -> RUNNER;
            default -> throw new IllegalArgumentException("CODE_ENGINE must be auto or runner, not: " + value);
        };
    }

    /** Le bac à sable peut-il servir de repli ? */
    public boolean sandboxFallback() {
        return this == AUTO;
    }
}
