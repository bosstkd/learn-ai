package com.learnai.exercise;

import java.time.Duration;
import java.util.List;

/**
 * Story #254 : exercice noté exécuté par runner-service quand il a un moteur Docker (santé), sinon par le bac à sable
 * (environnement sans socket Docker, comme DevPilot), sinon indisponible (503).
 */
public class RoutingCodeRunner implements CodeRunner {

    private final CodeRunner primary;
    private final CodeRunner fallback;

    public RoutingCodeRunner(CodeRunner primary, CodeRunner fallback) {
        this.primary = primary;
        this.fallback = fallback;
    }

    @Override
    public boolean available() {
        return primary.available() || fallback.available();
    }

    @Override
    public RunReport run(String code, List<CodeExercise.Test> tests, Duration timeout) {
        if (primary.available()) {
            return primary.run(code, tests, timeout);
        }
        if (fallback.available()) {
            return fallback.run(code, tests, timeout);
        }
        throw CodeSandboxUnavailableException.unavailable();
    }
}
