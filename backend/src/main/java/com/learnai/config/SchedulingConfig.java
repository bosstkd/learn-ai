package com.learnai.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Tâches planifiées (reprise de la file d'envoi d'emails, purge des comptes jamais confirmés).
 * {@code app.scheduling.enabled=false} les désactive (tests : les tâches y sont appelées directement).
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "app.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class SchedulingConfig {
}
