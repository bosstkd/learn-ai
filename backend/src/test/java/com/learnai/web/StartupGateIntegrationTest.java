package com.learnai.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.learnai.support.InMemoryMongo;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.availability.ApplicationAvailability;
import org.springframework.boot.availability.AvailabilityChangeEvent;
import org.springframework.boot.availability.ReadinessState;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Fenêtre au démarrage : tant que les tâches de démarrage (migrations, chargement des données) ne sont pas
 * terminées, l'API répond 503 + Retry-After au lieu d'exécuter la requête sur des données pas encore migrées.
 */
@SpringBootTest
@AutoConfigureMockMvc
class StartupGateIntegrationTest {

    /** État de disponibilité observé par la dernière tâche de démarrage (exécutée après toutes les autres). */
    static final AtomicReference<ReadinessState> DURING_STARTUP = new AtomicReference<>();

    @TestConfiguration
    static class LastStartupTask {
        @Bean
        @Order(Ordered.LOWEST_PRECEDENCE)
        ApplicationRunner recordReadiness(ApplicationAvailability availability) {
            return args -> DURING_STARTUP.set(availability.getReadinessState());
        }
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        InMemoryMongo.register(registry);
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ApplicationContext context;

    @Autowired
    private ApplicationAvailability availability;

    @AfterEach
    void reopen() {
        AvailabilityChangeEvent.publish(context, ReadinessState.ACCEPTING_TRAFFIC);
    }

    @Test
    void theApiIsClosedWhileStartupTasksRunAndOpenAfterwards() throws Exception {
        assertThat(DURING_STARTUP.get()).isEqualTo(ReadinessState.REFUSING_TRAFFIC);
        assertThat(availability.getReadinessState()).isEqualTo(ReadinessState.ACCEPTING_TRAFFIC);
        mvc.perform(get("/api/health")).andExpect(status().isOk());
    }

    @Test
    void everyApiRouteAnswers503WithRetryAfterUntilReady() throws Exception {
        AvailabilityChangeEvent.publish(context, ReadinessState.REFUSING_TRAFFIC);

        mvc.perform(get("/api/health"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string("Retry-After", StartupGateFilter.RETRY_AFTER_SECONDS))
                .andExpect(jsonPath("$.message").value(StartupGateFilter.MESSAGE))
                .andExpect(jsonPath("$.errors").isEmpty());
        mvc.perform(get("/api/placement")).andExpect(status().isServiceUnavailable());
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isServiceUnavailable());
        // Hors API (sonde actuator, non relayée par Nginx) : non concerné.
        mvc.perform(get("/actuator/health")).andExpect(status().is(org.hamcrest.Matchers.not(503)));

        AvailabilityChangeEvent.publish(context, ReadinessState.ACCEPTING_TRAFFIC);
        mvc.perform(get("/api/health")).andExpect(status().isOk());
    }
}
