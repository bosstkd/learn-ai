package com.learnai.auth;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

/** Défi d'inscription déjà utilisé (usage unique), conservé jusqu'à son expiration (index TTL). */
@Document(collection = "registration_challenges")
public record UsedRegistrationChallenge(
        @Id String id,
        @Indexed(name = "ttl_registration_challenges", expireAfter = "0s") Instant expiresAt) {
}
