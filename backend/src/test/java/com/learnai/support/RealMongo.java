package com.learnai.support;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.containers.MongoDBContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Vrai serveur MongoDB (Testcontainers) pour les tests {@code *RealMongoIT} : complète mongo-java-server,
 * qui n'est qu'une simulation (index TTL, concurrence, commandes serveur). Démarré à la demande, une fois
 * par JVM. Image : propriété système {@code learnai.test.mongo-image} (défaut {@code mongo:7}).
 * Les classes de test portent {@code @Testcontainers(disabledWithoutDocker = true)} : ignorées sans Docker.
 */
public final class RealMongo {

    public static final String IMAGE = System.getProperty("learnai.test.mongo-image", "mongo:7");

    private static MongoDBContainer container;

    private RealMongo() {
    }

    public static synchronized MongoDBContainer container() {
        if (container == null) {
            container = new MongoDBContainer(DockerImageName.parse(IMAGE).asCompatibleSubstituteFor("mongo"));
            container.start();
        }
        return container;
    }

    public static void register(DynamicPropertyRegistry registry) {
        registry.add("spring.data.mongodb.host", () -> container().getHost());
        registry.add("spring.data.mongodb.port", () -> container().getMappedPort(27017));
        registry.add("spring.data.mongodb.database", () -> "learnai-it");
    }
}
