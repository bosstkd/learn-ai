package com.learnai.exercise;

import java.time.Duration;
import java.util.List;

/**
 * Exécution du code d'un apprenant contre les tests d'un exercice, dans le bac à sable (story #61). Implémentation :
 * {@link SandboxQueueRunner} (file de fichiers partagée avec le conteneur « sandbox », sans réseau) ;
 * {@link #UNAVAILABLE} quand aucun bac à sable n'est configuré.
 */
public interface CodeRunner {

    /** Le bac à sable tourne (battement récent). */
    boolean available();

    /**
     * Exécute {@code code} puis chaque test ; bloquant, au plus {@code timeout} (plus une marge de transport).
     *
     * @throws CodeSandboxUnavailableException bac à sable arrêté ou sans réponse
     */
    RunReport run(String code, List<CodeExercise.Test> tests, Duration timeout);

    CodeRunner UNAVAILABLE = new CodeRunner() {
        @Override
        public boolean available() {
            return false;
        }

        @Override
        public RunReport run(String code, List<CodeExercise.Test> tests, Duration timeout) {
            throw CodeSandboxUnavailableException.unavailable();
        }
    };

    /**
     * Compte rendu du bac à sable : {@code status} OK (tout a tourné), TIMEOUT (arrêté au délai : tests non terminés
     * échoués), ERROR (programme arrêté anormalement) ; {@code error} = erreur du code de l'apprenant (syntaxe,
     * exception à l'import) ou de l'exécution ; {@code output} = ses print() (tronqués).
     */
    record RunReport(Status status, int passed, int total, List<TestOutcome> tests, String error, String output,
                     boolean outputTruncated, long durationMs) {

        public RunReport {
            tests = tests == null ? List.of() : List.copyOf(tests);
        }
    }

    record TestOutcome(String name, boolean passed, String message) {
    }

    enum Status { OK, TIMEOUT, ERROR }
}
