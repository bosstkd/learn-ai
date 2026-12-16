package com.learnai.exercise;

/**
 * Story #250 : appel au service d'exécution Python isolé (runner-service). Ne lève JAMAIS d'exception : toute panne
 * (service arrêté, délai client dépassé, réponse illisible) donne {@link PythonRunOutcome#unavailable()}.
 */
public interface PythonRunClient {

    PythonRunOutcome run(String code);

    /** Aucun service configuré ({@code PYTHON_RUNNER_URL} vide) : toute exécution répond RUNNER_UNAVAILABLE. */
    PythonRunClient UNAVAILABLE = code -> PythonRunOutcome.unavailable();
}
