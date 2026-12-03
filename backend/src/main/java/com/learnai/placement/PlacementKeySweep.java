package com.learnai.placement;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Déploiement progressif (plusieurs instances, versions mélangées) : une ancienne instance encore en service peut
 * écrire un positionnement sous l'ancienne clé (identifiant de l'apprenant seul) APRÈS la migration 008. Au lieu
 * d'attendre le redémarrage suivant ({@link LegacyPlacementResultRecovery}), chaque instance cherche périodiquement
 * de telles clés ({@code PLACEMENT_KEY_SWEEP_INTERVAL}, PT1M ; existence testée sur un seul document) et rejoue
 * alors l'uniformisation {@link PlacementKeyMigration} (idempotente, conditionnée par la date : plusieurs instances
 * peuvent la rejouer en même temps).
 */
@Component
public class PlacementKeySweep {

    private static final Logger LOG = LoggerFactory.getLogger(PlacementKeySweep.class);

    private final PlacementKeyMigration keys;

    public PlacementKeySweep(PlacementKeyMigration keys) {
        this.keys = keys;
    }

    /** @return nombre de documents renommés (0 si aucune ancienne clé) */
    @Scheduled(initialDelayString = "${app.placement.key-sweep-interval:PT1M}",
            fixedDelayString = "${app.placement.key-sweep-interval:PT1M}")
    public int sweep() {
        if (!keys.hasLegacyKeys()) {
            return 0;
        }
        int renamed = keys.migrate();
        if (renamed > 0) {
            LOG.warn("{} placement document(s) written under the former key (older instance still running?) "
                    + "renamed by {}.", renamed, keys.id());
        }
        return renamed;
    }
}
