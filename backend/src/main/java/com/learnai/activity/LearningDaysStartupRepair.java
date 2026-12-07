package com.learnai.activity;

import java.time.Clock;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Story #113 : au démarrage (après les migrations), reconstitue les jours d'apprentissage des actions de la période
 * {@code LEARNING_DAYS_REPAIR_WINDOW} (P2D ; PT0S = off) à partir de leurs traces ({@link LearningDaysRebuild}) :
 * une action dont le jour n'a pas été écrit (arrêt brutal avant l'écriture ou avant la réécriture de
 * {@link LearningActivity#retryPending}) compte de nouveau. Idempotente ; échec = WARN, démarrage poursuivi.
 */
@Component
@Order(10)
public class LearningDaysStartupRepair implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(LearningDaysStartupRepair.class);

    private final LearningDaysRebuild rebuild;
    private final Clock clock;
    private final Duration window;

    public LearningDaysStartupRepair(LearningDaysRebuild rebuild, Clock clock,
                                     @Value("${app.activity.repair-window:P2D}") Duration window) {
        if (window == null || window.isNegative()) {
            throw new IllegalArgumentException("app.activity.repair-window must be zero or positive");
        }
        this.rebuild = rebuild;
        this.clock = clock;
        this.window = window;
    }

    @Override
    public void run(ApplicationArguments args) {
        repair();
    }

    /** @return nombre de jours écrits (créés ou complétés), 0 si désactivée ou en échec */
    public int repair() {
        if (window.isZero()) {
            return 0;
        }
        try {
            int written = rebuild.rebuild(LearningDaysRebuild.ALL_SOURCES, clock.instant().minus(window));
            log.info("Learning days of the last {} checked against the learning records ({} days written)", window,
                    written);
            return written;
        } catch (RuntimeException e) {
            log.warn("Learning days repair failed: {}", e.toString());
            return 0;
        }
    }
}
