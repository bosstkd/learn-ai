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

/**
 * Bac à sable des exercices de code (story #61) : {@code app.code-sandbox.dir} (env {@code CODE_SANDBOX_DIR}) = dossier
 * de la file partagée avec le conteneur « sandbox » ; vide => {@link CodeRunner#UNAVAILABLE} (exercices affichés,
 * exécution refusée en 503).
 */
@Configuration
public class CodeSandboxConfig {

    private static final Logger LOG = LoggerFactory.getLogger(CodeSandboxConfig.class);

    @Bean
    public CodeRunner codeRunner(@Value("${app.code-sandbox.dir:}") String dir, ObjectMapper mapper, Clock clock,
                                 @Value("${app.code-sandbox.heartbeat-max-age:PT15S}") Duration heartbeatMaxAge) {
        if (dir == null || dir.isBlank()) {
            LOG.info("No code sandbox configured (CODE_SANDBOX_DIR): code exercises cannot be run");
            return CodeRunner.UNAVAILABLE;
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
}
