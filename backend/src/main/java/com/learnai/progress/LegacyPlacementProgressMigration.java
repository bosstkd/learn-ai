package com.learnai.progress;

import java.time.Clock;
import java.time.Instant;
import com.learnai.migration.DataMigration;
import org.springframework.stereotype.Component;

/**
 * Convertit au démarrage les documents {@code course_progress} de l'ancien format (source PLACEMENT) : la
 * validation par positionnement est désormais déduite de {@code placement_results}, qui liste déjà ces cours.
 * Chaque document est traité indépendamment et l'opération est idempotente : une interruption est sans effet
 * sur les statuts affichés (la lecture ignore déjà ces validations, voir {@link CourseProgress#learningStatus()})
 * et la conversion reprend au démarrage suivant. Exécutée une fois par base ({@code migration.DataMigrationRunner}).
 */
@Component
public class LegacyPlacementProgressMigration implements DataMigration {

    public static final String ID = "001-progress-placement-source";

    private final CourseProgressRepository progressRepository;
    private final Clock clock;

    public LegacyPlacementProgressMigration(CourseProgressRepository progressRepository, Clock clock) {
        this.progressRepository = progressRepository;
        this.clock = clock;
    }

    @Override
    public String id() {
        return ID;
    }

    /** @return nombre de documents convertis */
    @Override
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
