package com.learnai.exercise;

import java.time.Duration;
import java.util.List;

/**
 * Exécution du code d'un apprenant contre les tests d'un exercice (story #61). Implémentations : story #254
 * {@link RunnerCodeRunner} (service d'exécution isolé runner-service, un conteneur jetable par exécution),
 * {@link SandboxQueueRunner} (file de fichiers partagée avec le conteneur « sandbox », sans réseau), réunies par
 * {@link RoutingCodeRunner} (runner-service d'abord, bac à sable s'il n'a pas de moteur Docker) ;
 * {@link #UNAVAILABLE} quand rien n'est configuré.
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
                     boolean outputTruncated, long durationMs, String code, String engine) {

        public RunReport {
            tests = tests == null ? List.of() : List.copyOf(tests);
        }

        /** Sans code d'issue détaillé (bac à sable de la story #61). */
        public RunReport(Status status, int passed, int total, List<TestOutcome> tests, String error, String output,
                         boolean outputTruncated, long durationMs) {
            this(status, passed, total, tests, error, output, outputTruncated, durationMs, null, null);
        }

        RunReport withEngine(String name) {
            return new RunReport(status, passed, total, tests, error, output, outputTruncated, durationMs, code, name);
        }
    }

    /**
     * Story #254 : {@code status} = statut générique du test (PASSED, ASSERTION, EXCEPTION, TIMEOUT, MEMORY_LIMIT,
     * SYNTAX_ERROR), traduit par le front ; null si inconnu.
     */
    record TestOutcome(String name, boolean passed, String message, String status) {
        public TestOutcome(String name, boolean passed, String message) {
            this(name, passed, message, passed ? "PASSED" : null);
        }
    }

    /** Story #254 : moteurs d'exécution (réponse {@code engine}). */
    String RUNNER_SERVICE = "runner-service";
    String SANDBOX = "sandbox";

    enum Status { OK, TIMEOUT, ERROR }
}
