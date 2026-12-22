package com.learnai.runner;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

/**
 * Faux moteur Docker en mémoire : garde les conteneurs existants (équivalent de « docker ps -a ») et simule l'issue
 * d'un programme selon son code. Pannes programmables pour vérifier la suppression garantie.
 */
class FakeDockerEngine implements DockerEngine {
    /** Story #339 : délai demandé au dernier await (exécution ou validation). */
    volatile Duration lastTimeout;
    record Outcome(Integer exitCode, String stdout, String stderr, boolean hang) {
        static Outcome exit(int code, String out, String err) {
            return new Outcome(code, out, err, false);
        }

        static Outcome hanging() {
            return new Outcome(null, "", "", true);
        }
    }

    final Set<String> containers = ConcurrentHashMap.newKeySet();
    final Map<String, Map<String, Object>> bodies = new ConcurrentHashMap<>();
    final Map<String, String> codes = new ConcurrentHashMap<>();
    final List<String> calls = java.util.Collections.synchronizedList(new ArrayList<>());
    final AtomicInteger concurrent = new AtomicInteger();
    final AtomicInteger maxConcurrent = new AtomicInteger();
    volatile Function<String, Outcome> behaviour = code -> Outcome.exit(0, "ok\n", "");
    volatile String failOn;
    volatile int removeFailures;
    volatile boolean available = true;
    volatile CountDownLatch gate;

    @Override
    public void create(String name, Map<String, Object> body) {
        calls.add("create");
        maybeFail("create");
        containers.add(name);
        bodies.put(name, body);
        @SuppressWarnings("unchecked")
        List<String> cmd = (List<String>) body.get("Cmd");
        codes.put(name, cmd.get(0));
    }

    @Override
    public void start(String name) {
        calls.add("start");
        maybeFail("start");
        int now = concurrent.incrementAndGet();
        maxConcurrent.accumulateAndGet(now, Math::max);
    }

    @Override
    public OptionalInt await(String name, Duration timeout) {
        calls.add("wait");
        lastTimeout = timeout;
        try {
            maybeFail("wait");
            CountDownLatch g = gate;
            if (g != null) {
                try {
                    g.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            Outcome outcome = behaviour.apply(codes.get(name));
            return outcome.hang() ? OptionalInt.empty() : OptionalInt.of(outcome.exitCode());
        } finally {
            concurrent.decrementAndGet();
        }
    }

    @Override
    public DockerLogs.Captured logs(String name, int maxBytesPerStream) {
        calls.add("logs");
        maybeFail("logs");
        Outcome outcome = behaviour.apply(codes.get(name));
        return new DockerLogs.Captured(cut(outcome.stdout(), maxBytesPerStream), cut(outcome.stderr(), maxBytesPerStream),
                outcome.stdout().length() > maxBytesPerStream, outcome.stderr().length() > maxBytesPerStream);
    }

    private static String cut(String s, int max) {
        return s.length() > max ? s.substring(0, max) : s;
    }

    /** Story #251 : entrée standard reçue par conteneur (jeton de validation). */
    final Map<String, byte[]> stdin = new ConcurrentHashMap<>();

    @Override
    public StdinStream attachStdin(String name) {
        calls.add("attach");
        maybeFail("attach");
        return new StdinStream() {
            @Override
            public void send(byte[] data) {
                stdin.put(name, data);
            }

            @Override
            public void close() {
            }
        };
    }

    @Override
    public boolean remove(String name) {
        calls.add("delete");
        synchronized (this) {
            if (removeFailures > 0) {
                removeFailures--;
                throw new DockerEngineException("delete failed (simulated)");
            }
        }
        return containers.remove(name);
    }

    @Override
    public boolean available() {
        return available;
    }

    private void maybeFail(String operation) {
        if (operation.equals(failOn)) {
            throw new DockerEngineException(operation + " failed (simulated)");
        }
    }
}
