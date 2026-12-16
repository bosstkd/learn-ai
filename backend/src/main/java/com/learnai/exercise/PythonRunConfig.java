package com.learnai.exercise;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Story #250 : client du service d'exécution Python. {@code app.python-runner.url} (env {@code PYTHON_RUNNER_URL},
 * compose : {@code http://runner:8090}) vide => {@link PythonRunClient#UNAVAILABLE} (503 CODE_RUNNER_UNAVAILABLE).
 */
@Configuration
public class PythonRunConfig {

    private static final Logger LOG = LoggerFactory.getLogger(PythonRunConfig.class);

    @Bean
    public PythonRunClient pythonRunClient(@Value("${app.python-runner.url:}") String url,
                                           @Value("${app.python-runner.client-timeout:PT15S}") Duration timeout,
                                           @Value("${app.python-runner.health-cache:PT10S}") Duration healthCache,
                                           ObjectMapper mapper) {
        if (timeout == null || timeout.isNegative() || timeout.isZero()) {
            throw new IllegalArgumentException("app.python-runner.client-timeout must be positive");
        }
        if (url == null || url.isBlank()) {
            LOG.warn("PYTHON_RUNNER_URL is empty: the Run button of code exercises answers « service unavailable »");
            return PythonRunClient.UNAVAILABLE;
        }
        if (!url.trim().matches("https?://.+")) {
            throw new IllegalArgumentException("PYTHON_RUNNER_URL must be an http(s) URL");
        }
        return new HttpPythonRunClient(url.trim(), timeout, mapper, healthCache);
    }
}
