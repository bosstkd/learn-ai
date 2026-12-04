package com.learnai.auth;

import jakarta.validation.constraints.Size;

/** Preuve de travail jointe à l'inscription : défi reçu de {@code GET /api/auth/register-challenge} + nonce trouvé. */
public record RegistrationProof(
        @Size(max = 200, message = "Invalid registration check.") String challenge,
        @Size(max = 32, message = "Invalid registration check.") String nonce) {
}
