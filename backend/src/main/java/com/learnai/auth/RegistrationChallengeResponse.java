package com.learnai.auth;

import java.time.Instant;

/**
 * Défi d'inscription : trouver un {@code nonce} tel que SHA-256(UTF-8 de {@code challenge + ":" + nonce}) commence
 * par {@code difficulty} bits à zéro. {@code difficulty = 0} : contrôle désactivé (preuve facultative).
 */
public record RegistrationChallengeResponse(String challenge, int difficulty, Instant expiresAt) {
}
