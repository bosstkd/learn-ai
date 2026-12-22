package com.learnai.runner;

import java.util.List;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Exécution d'un programme Python dans un conteneur NEUF : nom inscrit au journal, create, start, wait (délai),
 * logs (tronqués), puis suppression GARANTIE (finally ; en cas d'échec de la suppression, le nom reste au journal et
 * le nettoyage périodique {@link #sweep()} réessaie). Au plus {@code max-concurrent} exécutions simultanées (sémaphore
 * équitable) ; au-delà la requête attend au plus {@code queue-wait} puis reçoit RUNNER_BUSY.
 */
public class PythonRunner {
    private static final Logger LOG = LoggerFactory.getLogger(PythonRunner.class);

    private final RunnerProperties properties;
    private final DockerEngine engine;
    private final ContainerJournal journal;
    private final Semaphore slots;
    private final Set<String> inFlight = ConcurrentHashMap.newKeySet();

    public PythonRunner(RunnerProperties properties, DockerEngine engine, ContainerJournal journal) {
        this.properties = properties;
        this.engine = engine;
        this.journal = journal;
        this.slots = new Semaphore(properties.maxConcurrent(), true);
    }

    public RunResult run(String code) {
        return withSlot(() -> execute(ContainerSpec::body, code, null, properties.timeout()));
    }

    /**
     * Story #251 : VALIDATION par les tests cachés : conteneur du harnais {@code validate.py} (charge JSON en argument),
     * jeton écrit sur l'entrée standard juste après le démarrage. Mêmes limites, même file, même suppression.
     */
    public RunResult validate(String payload, byte[] stdin) {
        return withSlot(() -> execute(ContainerSpec::validationBody, payload, stdin,
                properties.validationTimeout()));
    }

    private RunResult withSlot(java.util.function.Supplier<RunResult> action) {
        long waitStarted = System.nanoTime();
        boolean acquired;
        try {
            acquired = slots.tryAcquire(properties.queueWait().toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return RunResult.busy(elapsedMs(waitStarted));
        }
        if (!acquired) {
            return RunResult.busy(elapsedMs(waitStarted));
        }
        try {
            return action.get();
        } finally {
            slots.release();
        }
    }

    /** Exécutions en cours. */
    public int running() {
        return properties.maxConcurrent() - slots.availablePermits();
    }

    private RunResult execute(java.util.function.BiFunction<RunnerProperties, String, java.util.Map<String, Object>> spec,
                              String argument, byte[] stdin, java.time.Duration timeout) {
        String name = ContainerSpec.newName();
        inFlight.add(name);
        long started = System.nanoTime();
        try {
            journal.add(name);
            engine.create(name, spec.apply(properties, argument));
            if (stdin == null) {
                engine.start(name);
            } else {
                try (DockerEngine.StdinStream input = engine.attachStdin(name)) {
                    engine.start(name);
                    input.send(stdin);
                }
            }
            OptionalInt exit = engine.await(name, timeout);
            DockerLogs.Captured output = engine.logs(name, properties.maxOutputBytes());
            boolean timedOut = exit.isEmpty();
            int exitCode = exit.orElse(-1);
            RunStatus status = RunStatus.classify(timedOut, exitCode, output.truncated());
            return new RunResult(status, timedOut ? null : exitCode, output.stdout(), output.stderr(),
                    output.stdoutTruncated(), output.stderrTruncated(), elapsedMs(started), message(status));
        } catch (DockerEngineException | java.io.UncheckedIOException e) {
            LOG.warn("python run {} failed: {}", name, e.getMessage());
            return RunResult.unavailable("Code cannot be run right now. Please try again later.");
        } finally {
            removeQuietly(name);
            inFlight.remove(name);
        }
    }

    private static String message(RunStatus status) {
        return switch (status) {
            case TIMEOUT -> "The program was stopped after the time limit.";
            case MEMORY_LIMIT -> "The program used more memory than allowed.";
            case OUTPUT_TRUNCATED -> "The output was too long and has been truncated.";
            default -> null;
        };
    }

    private void removeQuietly(String name) {
        try {
            engine.remove(name);
            journal.remove(name);
        } catch (RuntimeException e) {
            LOG.warn("container {} not removed yet ({}), the periodic cleanup will retry", name, e.getMessage());
        }
    }

    /**
     * Nettoyage des ORPHELINS : conteneurs du journal qui ne sont plus en cours (suppression échouée, arrêt brutal du
     * service). Renvoie le nombre de noms retirés du journal.
     */
    public int sweep() {
        int cleaned = 0;
        List<String> names = journal.names();
        for (String name : names) {
            if (inFlight.contains(name)) {
                continue;
            }
            try {
                boolean existed = engine.remove(name);
                journal.remove(name);
                cleaned++;
                if (existed) {
                    LOG.info("orphan container {} removed", name);
                }
            } catch (RuntimeException e) {
                LOG.warn("orphan container {} not removed: {}", name, e.getMessage());
            }
        }
        return cleaned;
    }

    private static long elapsedMs(long since) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - since);
    }
}
