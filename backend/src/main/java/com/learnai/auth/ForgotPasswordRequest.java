package com.learnai.auth;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Demande de lien de réinitialisation du mot de passe. */
public record ForgotPasswordRequest(
        @NotBlank(message = "Email is required.") @Email(message = "Please enter a valid email address.")
        @Size(max = 254, message = "Email must not exceed 254 characters.") String email) {
}
