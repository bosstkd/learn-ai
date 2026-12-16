package com.learnai.runner;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Story #254 : JETON partagé entre le backend et ce service. Toute demande d'exécution ({@code /api/runs},
 * {@code /api/validations}) doit porter l'en-tête {@link #HEADER} égal au jeton (comparaison en temps constant),
 * EN PLUS de l'isolement réseau (réseau interne runner-api).
 * <p>
 * Jeton : {@code runner.api-token} (env {@code RUNNER_API_TOKEN}) sinon le contenu du fichier
 * {@code runner.api-token-file} (env {@code RUNNER_API_TOKEN_FILE}, écrit par le backend sur le volume nommé
 * {@code runner-secret}, relu à chaque demande tant qu'il change : le backend peut démarrer après ce service). Un jeton
 * fait au moins {@link #MIN_LENGTH} caractères. Sans jeton lisible : toute exécution est REFUSÉE (401) si
 * {@code runner.api-token-required} (défaut true) ; {@code false} = service ouvert (développement, tests).
 */
@Component
public class RunnerAuthentication {
    public static final String HEADER = "X-Runner-Token";
    public static final int MIN_LENGTH = 32;
    private static final Logger LOG = LoggerFactory.getLogger(RunnerAuthentication.class);

    /** État de l'authentification, exposé par la santé. */
    public enum State { REQUIRED, MISSING_TOKEN, DISABLED }

    private final String configured;
    private final Path file;
    private final boolean required;
    private volatile String cached;
    private volatile long cachedModified = Long.MIN_VALUE;

    public RunnerAuthentication(@Value("${runner.api-token:}") String token,
                                @Value("${runner.api-token-file:}") String file,
                                @Value("${runner.api-token-required:true}") boolean required) {
        this.configured = token == null ? "" : token.trim();
        if (!configured.isEmpty() && configured.length() < MIN_LENGTH) {
            throw new IllegalArgumentException("RUNNER_API_TOKEN must have at least " + MIN_LENGTH + " characters");
        }
        this.file = file == null || file.isBlank() ? null : Path.of(file.trim());
        this.required = required;
        if (state() == State.MISSING_TOKEN) {
            LOG.warn("No runner token yet (RUNNER_API_TOKEN / RUNNER_API_TOKEN_FILE): every run is refused until it exists");
        } else if (state() == State.DISABLED) {
            LOG.warn("runner.api-token-required=false and no token: the run API is open to its network");
        }
    }

    public State state() {
        if (token() != null) {
            return State.REQUIRED;
        }
        return required ? State.MISSING_TOKEN : State.DISABLED;
    }

    /** La demande peut-elle exécuter du code ? */
    public boolean accepts(String presented) {
        String expected = token();
        if (expected == null) {
            return !required;
        }
        return presented != null && MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                presented.trim().getBytes(StandardCharsets.UTF_8));
    }

    /** Jeton attendu, null s'il n'y en a pas (encore). */
    String token() {
        if (!configured.isEmpty()) {
            return configured;
        }
        if (file == null) {
            return null;
        }
        try {
            long modified = Files.getLastModifiedTime(file).toMillis();
            if (modified != cachedModified) {
                String read = Files.readString(file, StandardCharsets.UTF_8).trim();
                cached = read.length() >= MIN_LENGTH ? read : null;
                cachedModified = modified;
            }
            return cached;
        } catch (IOException e) {
            return null;
        }
    }
}
