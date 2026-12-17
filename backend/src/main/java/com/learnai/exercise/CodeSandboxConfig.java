package com.learnai.exercise;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

/**
 * Bac à sable des exercices de code (story #61) : {@code app.code-sandbox.dir} (env {@code CODE_SANDBOX_DIR}) = dossier
 * de la file partagée avec le conteneur « sandbox » ; vide => bac à sable désactivé.
 * <p>
 * Story #254 : l'exercice NOTÉ passe d'abord par le service d'exécution runner-service ({@link RunnerCodeRunner}),
 * puis par le bac à sable s'il n'a pas de moteur Docker ({@link RoutingCodeRunner}) ; ni l'un ni l'autre => 503.
 * Story #263 : {@code CODE_ENGINE=runner} ({@link CodeEngine#RUNNER}, recette) supprime ce repli : un seul moteur.
 */
@Configuration
public class CodeSandboxConfig {

    private static final Logger LOG = LoggerFactory.getLogger(CodeSandboxConfig.class);

    @Bean
    public SandboxQueueRunner codeSandbox(@Value("${app.code-sandbox.dir:}") String dir, ObjectMapper mapper,
                                          Clock clock,
                                          @Value("${app.code-sandbox.heartbeat-max-age:PT15S}") Duration heartbeatMaxAge) {
        if (dir == null || dir.isBlank()) {
            LOG.info("No code sandbox configured (CODE_SANDBOX_DIR)");
            return SandboxQueueRunner.disabled(mapper, clock);
        }
        Path root = Path.of(dir);
        for (String sub : new String[] {"jobs", "results"}) {
            try {
                Files.createDirectories(root.resolve(sub));
            } catch (IOException e) {
                LOG.warn("Cannot prepare the code sandbox folder {}: {}", root.resolve(sub), e.toString());
            }
        }
        return new SandboxQueueRunner(root, mapper, clock, heartbeatMaxAge);
    }

    @Bean
    @Primary
    public CodeRunner codeRunner(RunnerServiceClient runnerService, SandboxQueueRunner codeSandbox,
                                 @Value("${app.code-engine:auto}") String engine) {
        return codeRunnerFor(CodeEngine.parse(engine), new RunnerCodeRunner(runnerService.client()), codeSandbox);
    }

    /** Story #263 : moteur de l'exercice noté selon le mode (pur). */
    static CodeRunner codeRunnerFor(CodeEngine engine, CodeRunner runnerService, CodeRunner sandbox) {
        if (!engine.sandboxFallback()) {
            LOG.info("CODE_ENGINE=runner: graded exercises run in runner-service only (no sandbox fallback)");
            return new RoutingCodeRunner(runnerService, CodeRunner.UNAVAILABLE);
        }
        return new RoutingCodeRunner(runnerService, sandbox);
    }
}
