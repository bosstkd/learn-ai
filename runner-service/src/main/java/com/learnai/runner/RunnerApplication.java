package com.learnai.runner;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Service INTERNE d'exécution de code Python (story #248) : chaque exécution = un conteneur Docker NEUF de l'image
 * learnai-python-runner, créé par le proxy restreint du socket Docker, puis supprimé. Joignable seulement sur le
 * réseau Docker interne (aucun port publié) ; n'a PAS accès au socket Docker lui-même.
 */
@SpringBootApplication
@EnableScheduling
@ConfigurationPropertiesScan
public class RunnerApplication {
    public static void main(String[] args) {
        SpringApplication.run(RunnerApplication.class, args);
    }
}
