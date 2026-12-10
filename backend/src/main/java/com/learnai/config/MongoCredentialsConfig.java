package com.learnai.config;

import com.mongodb.MongoCredential;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.mongo.MongoClientSettingsBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;

/**
 * Accès authentifié à MongoDB (story #31) : identifiants injectés par variables d'environnement
 * ({@code MONGODB_USERNAME}, {@code MONGODB_PASSWORD}, {@code MONGODB_AUTH_DATABASE}).
 *
 * <p>Utilisateur vide = connexion sans authentification (MongoDB local, tests). Utilisateur sans mot de passe =
 * démarrage refusé (erreur de configuration plutôt qu'un échec d'authentification à la première requête). Appliqué
 * APRÈS la configuration standard de Spring Boot (hôte, port), qui ne pose aucun identifiant.
 */
@Configuration
public class MongoCredentialsConfig {

    @Bean
    @Order(Ordered.LOWEST_PRECEDENCE)
    MongoClientSettingsBuilderCustomizer mongoCredentials(
            @Value("${app.mongodb.username:}") String username,
            @Value("${app.mongodb.password:}") String password,
            @Value("${app.mongodb.authentication-database:admin}") String authenticationDatabase) {
        Optional<MongoCredential> credential = credentialOf(username, password, authenticationDatabase);
        return builder -> credential.ifPresent(builder::credential);
    }

    /** Identifiants à utiliser (vide = sans authentification) ; pur, testé par {@code MongoCredentialsConfigTest}. */
    static Optional<MongoCredential> credentialOf(String username, String password, String authenticationDatabase) {
        if (username == null || username.isBlank()) {
            if (password != null && !password.isEmpty()) {
                throw new IllegalStateException("MONGODB_PASSWORD is set but MONGODB_USERNAME is empty.");
            }
            return Optional.empty();
        }
        if (password == null || password.isEmpty()) {
            throw new IllegalStateException("MONGODB_USERNAME is set but MONGODB_PASSWORD is empty.");
        }
        String database = authenticationDatabase == null || authenticationDatabase.isBlank()
                ? "admin" : authenticationDatabase.trim();
        return Optional.of(MongoCredential.createCredential(username.trim(), database, password.toCharArray()));
    }
}
