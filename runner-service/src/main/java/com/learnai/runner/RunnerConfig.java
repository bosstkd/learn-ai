package com.learnai.runner;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class RunnerConfig {
    @Bean
    DockerEngine dockerEngine(RunnerProperties properties, ObjectMapper json) {
        return new HttpDockerEngine(properties, json);
    }

    @Bean
    ContainerJournal containerJournal(RunnerProperties properties) {
        return new ContainerJournal(properties.journalDir());
    }

    /** Story #351 : mesures du chargement des bibliothèques, comparées au budget configuré. */
    @Bean
    PreloadMeasurements preloadMeasurements(RunnerProperties properties) {
        return new PreloadMeasurements(properties.preloadAllowance().toMillis());
    }

    @Bean
    PythonRunner pythonRunner(RunnerProperties properties, DockerEngine engine, ContainerJournal journal) {
        return new PythonRunner(properties, engine, journal);
    }
}
