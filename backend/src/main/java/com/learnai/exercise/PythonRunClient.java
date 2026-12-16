package com.learnai.exercise;

import java.util.List;

/**
 * Story #250 : appel au service d'exécution Python isolé (runner-service). Ne lève JAMAIS d'exception : toute panne
 * (service arrêté, délai client dépassé, réponse illisible) donne {@link PythonRunOutcome#unavailable()}.
 */
public interface PythonRunClient {

    PythonRunOutcome run(String code);

    /**
     * Story #251 : VALIDATION ({@code POST <url>/api/validations}) : code de l'apprenant, code des tests cachés (dans
     * l'ordre), jeton écrit sur l'entrée standard du harnais, délai par test. Issue BRUTE : la ligne signée par le
     * jeton est dans stdout. Par défaut : indisponible.
     */
    default PythonRunOutcome validate(String code, List<String> tests, String token, int testTimeoutMs) {
        return PythonRunOutcome.unavailable();
    }

    /**
     * Story #254 : validation DÉTAILLÉE ({@code details}) : tests VISIBLES d'un exercice noté, la ligne signée porte en
     * plus messages et sortie de l'apprenant. Jamais pour des tests cachés. Par défaut : comme sans détails.
     */
    default PythonRunOutcome validate(String code, List<String> tests, String token, int testTimeoutMs,
                                      boolean details) {
        return validate(code, tests, token, testTimeoutMs);
    }

    /** Story #251 : service joignable et capable d'exécuter (santé), sans exception. */
    default boolean available() {
        return true;
    }

    /** Aucun service configuré ({@code PYTHON_RUNNER_URL} vide) : toute exécution répond RUNNER_UNAVAILABLE. */
    PythonRunClient UNAVAILABLE = new PythonRunClient() {
        @Override
        public PythonRunOutcome run(String code) {
            return PythonRunOutcome.unavailable();
        }

        @Override
        public boolean available() {
            return false;
        }
    };
}
