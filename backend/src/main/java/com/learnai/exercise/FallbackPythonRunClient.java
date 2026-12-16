package com.learnai.exercise;

import java.util.List;

/**
 * Story #254 : service d'exécution runner-service quand il peut exécuter (santé : moteur Docker joignable, jeton
 * présent), sinon le bac à sable ({@link SandboxPythonRunClient}), sinon indisponible. Dans l'environnement DevPilot
 * (aucun socket Docker), « Run » et « Validate » exécutent donc VRAIMENT le code, dans le bac à sable.
 */
public class FallbackPythonRunClient implements PythonRunClient {

    private final PythonRunClient primary;
    private final PythonRunClient fallback;

    public FallbackPythonRunClient(PythonRunClient primary, PythonRunClient fallback) {
        this.primary = primary;
        this.fallback = fallback;
    }

    private PythonRunClient chosen() {
        if (primary.available()) {
            return primary;
        }
        return fallback.available() ? fallback : null;
    }

    @Override
    public PythonRunOutcome run(String code) {
        PythonRunClient client = chosen();
        return client == null ? PythonRunOutcome.unavailable() : client.run(code);
    }

    @Override
    public PythonRunOutcome validate(String code, List<String> tests, String token, int testTimeoutMs) {
        return validate(code, tests, token, testTimeoutMs, false);
    }

    @Override
    public PythonRunOutcome validate(String code, List<String> tests, String token, int testTimeoutMs,
                                     boolean details) {
        PythonRunClient client = chosen();
        return client == null ? PythonRunOutcome.unavailable()
                : client.validate(code, tests, token, testTimeoutMs, details);
    }

    @Override
    public boolean available() {
        return primary.available() || fallback.available();
    }
}
