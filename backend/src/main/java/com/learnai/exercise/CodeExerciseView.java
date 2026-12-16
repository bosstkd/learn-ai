package com.learnai.exercise;

import java.time.Instant;
import java.util.List;

/**
 * Exercice de code présenté à l'apprenant (story #61) : énoncé (Markdown), code de départ, NOMS des tests (leur code
 * reste sur le serveur), délai et longueur maximale ; {@code sandboxAvailable} = exécution possible maintenant ;
 * {@code best}/{@code last} = scores précédents (null avant la 1re exécution), {@code lastCode} = dernier code envoyé ;
 * story #251 : {@code validation} = état du bouton « Validate » (tests cachés).
 */
public record CodeExerciseView(String courseId, String exerciseId, String title, String prompt, String starterCode,
                               List<String> tests, int timeoutSeconds, int maxCodeLength, boolean sandboxAvailable,
                               Score best, Score last, String lastCode, int runs,
                               ExerciseValidationStatus validation) {

    /** Sans état de validation (story #251 : posé par {@link #withValidation}). */
    public CodeExerciseView(String courseId, String exerciseId, String title, String prompt, String starterCode,
                            List<String> tests, int timeoutSeconds, int maxCodeLength, boolean sandboxAvailable,
                            Score best, Score last, String lastCode, int runs) {
        this(courseId, exerciseId, title, prompt, starterCode, tests, timeoutSeconds, maxCodeLength, sandboxAvailable,
                best, last, lastCode, runs, null);
    }

    public CodeExerciseView withValidation(ExerciseValidationStatus status) {
        return new CodeExerciseView(courseId, exerciseId, title, prompt, starterCode, tests, timeoutSeconds,
                maxCodeLength, sandboxAvailable, best, last, lastCode, runs, status);
    }

    /** Tests passés sur le total, à une date. */
    public record Score(int passed, int total, Instant at) {
    }
}
