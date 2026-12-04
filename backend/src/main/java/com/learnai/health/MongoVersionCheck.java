package com.learnai.health;

import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;

/**
 * Signale au démarrage une version de MongoDB antérieure à la cible ({@value #RECOMMENDED_MAJOR}.x).
 * {@code mongo:4.4} n'est plus maintenu : il n'est gardé que pour les machines sans AVX ; sur une
 * infrastructure compatible, utiliser {@code MONGO_IMAGE=mongo:7} (voir docs/02-installation.md).
 */
@Component
@Order(0)
public class MongoVersionCheck implements ApplicationRunner {

    private static final Logger LOG = LoggerFactory.getLogger(MongoVersionCheck.class);
    public static final int RECOMMENDED_MAJOR = 7;

    private final MongoTemplate mongo;
    private volatile String serverVersion;

    public MongoVersionCheck(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            serverVersion = String.valueOf(mongo.executeCommand(new Document("buildInfo", 1)).get("version"));
        } catch (RuntimeException e) {
            LOG.warn("Cannot read the MongoDB server version: {}", e.getMessage());
            return;
        }
        if (isOutdated(serverVersion)) {
            LOG.warn("MongoDB {} is outdated and no longer maintained: use mongo:{} (MONGO_IMAGE) on an "
                    + "AVX-capable host.", serverVersion, RECOMMENDED_MAJOR);
        } else {
            LOG.info("MongoDB server version {}", serverVersion);
        }
    }

    /** Version lue au démarrage (null si inconnue). */
    public String serverVersion() {
        return serverVersion;
    }

    /** Vrai si la version majeure est illisible ou inférieure à {@link #RECOMMENDED_MAJOR}. */
    public static boolean isOutdated(String version) {
        if (version == null) {
            return true;
        }
        String major = version.trim().split("\\.", 2)[0];
        try {
            return Integer.parseInt(major) < RECOMMENDED_MAJOR;
        } catch (NumberFormatException e) {
            return true;
        }
    }
}
