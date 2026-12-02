package com.learnai.support;

import de.bwaldvogel.mongo.MongoServer;
import de.bwaldvogel.mongo.backend.memory.MemoryBackend;
import java.net.InetSocketAddress;
import org.springframework.test.context.DynamicPropertyRegistry;

/** Serveur MongoDB en mémoire partagé par les tests d'intégration (démarré une fois par JVM). */
public final class InMemoryMongo {

    private static final MongoServer SERVER = new MongoServer(new MemoryBackend());
    private static final InetSocketAddress ADDRESS = SERVER.bind();

    static {
        Runtime.getRuntime().addShutdownHook(new Thread(SERVER::shutdownNow));
    }

    private InMemoryMongo() {
    }

    public static void register(DynamicPropertyRegistry registry) {
        registry.add("spring.data.mongodb.host", ADDRESS::getHostString);
        registry.add("spring.data.mongodb.port", ADDRESS::getPort);
        registry.add("spring.data.mongodb.database", () -> "learnai-test");
    }
}
