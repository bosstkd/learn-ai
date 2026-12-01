package com.learnai.progress;

import java.time.Clock;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Convertit au démarrage les documents {@code course_progress} de l'ancien format (source PLACEMENT) : la
 * validation par positionnement est désormais déduite de {@code placement_results}, qui liste déjà ces cours.
 * Chaque document est traité indépendamment et l'opération est idempotente : une interruption est sans effet
 * sur les statuts affichés (la lecture ignore déjà ces validations, voir {@link CourseProgress#learningStatus()})
 * et la conversion reprend au démarrage suivant.
 */
@Component
@Order(3)
public class LegacyPlacementProgressMigration implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(LegacyPlacementProgressMigration.class);

    private final CourseProgressRepository progressRepository;
    private final Clock clock;

    public LegacyPlacementProgressMigration(CourseProgressRepository progressRepository, Clock clock) {
        this.progressRepository = progressRepository;
        this.clock = clock;
    }

    @Override
    public void run(ApplicationArguments args) {
        int converted = migrate();
        if (converted > 0) {
            log.info("Converted {} legacy placement progress document(s).", converted);
        }
    }

    /** @return nombre de documents convertis */
    public int migrate() {
        Instant now = clock.instant();
        int converted = 0;
        for (CourseProgress p : progressRepository.findBySource(ProgressSource.PLACEMENT)) {
            if (p.revertPlacement(now)) {
                progressRepository.save(p);
            } else {
                progressRepository.delete(p);
            }
            converted++;
        }
        return converted;
    }
}
