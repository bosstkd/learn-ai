package com.learnai.exercise;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.auth.JwtSecrets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

/**
 * Story #250 : client du service d'exécution Python. {@code app.python-runner.url} (env {@code PYTHON_RUNNER_URL},
 * compose : {@code http://runner:8090}) vide => runner-service indisponible.
 * <p>
 * Story #254 : JETON partagé avec runner-service ({@code X-Runner-Token}) : {@code app.python-runner.token} (env
 * {@code PYTHON_RUNNER_TOKEN}, >= 32 caractères) sinon fichier {@code app.python-runner.token-file} (env
 * {@code PYTHON_RUNNER_TOKEN_FILE}) GÉNÉRÉ par le backend s'il n'existe pas (volume nommé {@code runner-secret},
 * monté en lecture seule par runner-service). Client principal = {@link FallbackPythonRunClient} : runner-service
 * s'il peut exécuter, sinon le bac à sable (environnement sans socket Docker), sinon 503.
 */
@Configuration
public class PythonRunConfig {

    private static final Logger LOG = LoggerFactory.getLogger(PythonRunConfig.class);
    public static final int MIN_TOKEN_LENGTH = 32;

    @Bean
    public RunnerServiceClient runnerServiceClient(@Value("${app.python-runner.url:}") String url,
                                                   @Value("${app.python-runner.client-timeout:PT20S}") Duration timeout,
                                                   @Value("${app.python-runner.health-cache:PT10S}") Duration healthCache,
                                                   @Value("${app.python-runner.token:}") String token,
                                                   @Value("${app.python-runner.token-file:}") String tokenFile,
                                                   ObjectMapper mapper) {
        if (timeout == null || timeout.isNegative() || timeout.isZero()) {
            throw new IllegalArgumentException("app.python-runner.client-timeout must be positive");
        }
        if (url == null || url.isBlank()) {
            LOG.warn("PYTHON_RUNNER_URL is empty: code exercises use the sandbox only (CODE_SANDBOX_DIR)");
            return new RunnerServiceClient(PythonRunClient.UNAVAILABLE);
        }
        if (!url.trim().matches("https?://.+")) {
            throw new IllegalArgumentException("PYTHON_RUNNER_URL must be an http(s) URL");
        }
        return new RunnerServiceClient(new HttpPythonRunClient(url.trim(), timeout, mapper, healthCache,
                tokenSupplier(token, tokenFile)));
    }

    /**
     * Jeton envoyé à runner-service (pur hors fichier) : valeur configurée, sinon fichier lu ou créé UNE fois au
     * démarrage (droits rw-r--r-- : runner-service, autre utilisateur, le lit sur le même volume), sinon aucun.
     */
    static Supplier<String> tokenSupplier(String token, String tokenFile) {
        String configured = token == null ? "" : token.trim();
        if (!configured.isEmpty()) {
            if (configured.length() < MIN_TOKEN_LENGTH) {
                throw new IllegalArgumentException("PYTHON_RUNNER_TOKEN must have at least " + MIN_TOKEN_LENGTH
                        + " characters");
            }
            return () -> configured;
        }
        if (tokenFile == null || tokenFile.isBlank()) {
            LOG.warn("No PYTHON_RUNNER_TOKEN[_FILE]: calls to the python runner carry no token (refused if it "
                    + "requires one)");
            return () -> null;
        }
        String read = JwtSecrets.readOrCreate(Path.of(tokenFile.trim()), "rw-r--r--", "Python runner token");
        if (read.length() < MIN_TOKEN_LENGTH) {
            throw new IllegalArgumentException("The python runner token file " + tokenFile + " is too short");
        }
        return () -> read;
    }

    @Bean
    @Primary
    public PythonRunClient pythonRunClient(RunnerServiceClient runnerService, SandboxQueueRunner codeSandbox,
                                           @Value("${app.code-sandbox.timeout:PT10S}") Duration sandboxTimeout,
                                           @Value("${app.code-engine:auto}") String engine) {
        return pythonRunClientFor(CodeEngine.parse(engine), runnerService.client(),
                new SandboxPythonRunClient(codeSandbox, sandboxTimeout));
    }

    /** Story #263 : client de « Run »/« Validate » selon le mode ({@link CodeEngine}) ; pur. */
    static PythonRunClient pythonRunClientFor(CodeEngine engine, PythonRunClient runnerService,
                                              PythonRunClient sandbox) {
        return new FallbackPythonRunClient(runnerService,
                engine.sandboxFallback() ? sandbox : PythonRunClient.UNAVAILABLE);
    }
}
