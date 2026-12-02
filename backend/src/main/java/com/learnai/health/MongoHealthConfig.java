package com.learnai.health;

import org.bson.Document;
import org.springframework.boot.actuate.health.AbstractHealthIndicator;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.mongodb.core.MongoTemplate;

/**
 * Remplace l'indicateur MongoDB de Spring Boot (commande {@code hello}, absente avant MongoDB 4.4.2 et du
 * serveur en mémoire des tests) par la commande {@code ping}, disponible sur toutes les versions.
 */
@Configuration
public class MongoHealthConfig {

    @Bean(name = "mongoHealthIndicator")
    public HealthIndicator mongoHealthIndicator(MongoTemplate mongoTemplate) {
        return new AbstractHealthIndicator("MongoDB health check failed") {
            @Override
            protected void doHealthCheck(Health.Builder builder) {
                Document result = mongoTemplate.executeCommand(new Document("ping", 1));
                Object ok = result.get("ok");
                if (ok instanceof Number n && n.doubleValue() == 1.0) {
                    builder.up();
                } else {
                    builder.down().withDetail("ping", result.toJson());
                }
            }
        };
    }
}
