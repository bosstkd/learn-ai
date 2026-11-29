package com.learnai.user;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

/** Compte apprenant. Le mot de passe n'est jamais stocké en clair : seul le hash BCrypt l'est. */
@Document(collection = "users")
public class User {

    @Id
    private String id;

    /** Email normalisé (trim + minuscules), unique. */
    @Indexed(unique = true, name = "uk_users_email")
    private String email;

    private String passwordHash;

    private Instant createdAt;

    protected User() {
    }

    public User(String email, String passwordHash, Instant createdAt) {
        this.email = email;
        this.passwordHash = passwordHash;
        this.createdAt = createdAt;
    }

    public String getId() {
        return id;
    }

    public String getEmail() {
        return email;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
