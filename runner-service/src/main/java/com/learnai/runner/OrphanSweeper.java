package com.learnai.runner;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Nettoyage des conteneurs orphelins au démarrage puis toutes les {@code runner.cleanup-interval}. */
@Component
public class OrphanSweeper implements ApplicationRunner {
    private final PythonRunner runner;

    public OrphanSweeper(PythonRunner runner) {
        this.runner = runner;
    }

    @Override
    public void run(ApplicationArguments args) {
        runner.sweep();
    }

    @Scheduled(fixedDelayString = "${runner.cleanup-interval:PT1M}", initialDelayString = "${runner.cleanup-interval:PT1M}")
    public void sweep() {
        runner.sweep();
    }
}
