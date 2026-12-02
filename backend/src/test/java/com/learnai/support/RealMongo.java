package com.learnai.support;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.MongoDBContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Vrai serveur MongoDB pour les tests {@code Real*IntegrationTest} / {@code *RealMongoIntegrationTest} :
 * complète mongo-java-server, qui n'est qu'une simulation (index TTL, concurrence, commandes serveur).
 * <ul>
 *   <li>Serveur externe si {@code LEARNAI_TEST_MONGO} (ou {@code -Dlearnai.test.mongo}) = {@code hôte:port} :
 *   aucun Docker requis ({@code scripts/real-mongo-tests.sh} démarre un {@code mongod} local) ; version
 *   attendue facultative : {@code LEARNAI_TEST_MONGO_MAJOR}.</li>
 *   <li>Sinon Testcontainers (une fois par JVM), image {@code -Dlearnai.test.mongo-image} (défaut {@code mongo:7}).</li>
 * </ul>
 * Les classes de test portent {@code @EnabledIf("com.learnai.support.RealMongo#available")} : ignorées sans
 * serveur externe ni Docker.
 */
public final class RealMongo {

    public static final String IMAGE = System.getProperty("learnai.test.mongo-image", "mongo:7");
    public static final String EXTERNAL = setting("learnai.test.mongo", "LEARNAI_TEST_MONGO");

    private static MongoDBContainer container;

    private RealMongo() {
    }

    /** Vrai si un serveur externe est configuré ou si Docker est disponible. */
    public static boolean available() {
        return EXTERNAL != null || DockerClientFactory.instance().isDockerAvailable();
    }

    /** Version majeure attendue du serveur (null si inconnue). */
    public static String expectedMajor() {
        String major = EXTERNAL != null ? setting("learnai.test.mongo-major", "LEARNAI_TEST_MONGO_MAJOR")
                : IMAGE.replaceAll("^mongo:(\\d+).*$", "$1");
        return major != null && major.matches("\\d+") ? major : null;
    }

    public static synchronized MongoDBContainer container() {
        if (container == null) {
            container = new MongoDBContainer(DockerImageName.parse(IMAGE).asCompatibleSubstituteFor("mongo"));
            container.start();
        }
        return container;
    }

    public static void register(DynamicPropertyRegistry registry) {
        if (EXTERNAL != null) {
            int colon = EXTERNAL.lastIndexOf(':');
            registry.add("spring.data.mongodb.host", () -> colon < 0 ? EXTERNAL : EXTERNAL.substring(0, colon));
            registry.add("spring.data.mongodb.port", () -> colon < 0 ? "27017" : EXTERNAL.substring(colon + 1));
        } else {
            registry.add("spring.data.mongodb.host", () -> container().getHost());
            registry.add("spring.data.mongodb.port", () -> container().getMappedPort(27017));
        }
        registry.add("spring.data.mongodb.database", () -> "learnai-it");
    }

    private static String setting(String property, String env) {
        String value = System.getProperty(property);
        if (value == null || value.isBlank()) {
            value = System.getenv(env);
        }
        return value == null || value.isBlank() ? null : value.trim();
    }
}
