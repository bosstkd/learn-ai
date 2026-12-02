package com.learnai.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Changement de mot de passe : identifiants actuels (comme la connexion) + nouveau mot de passe conforme. */
public record ChangePasswordRequest(
        @NotBlank(message = "Email is required.") String email,
        @NotBlank(message = "Current password is required.") String currentPassword,
        @NotBlank(message = "New password is required.")
        @Size(min = PasswordPolicy.MIN_LENGTH, max = PasswordPolicy.MAX_BYTES,
                message = "Password must be between 12 and 72 characters.")
        @Pattern(regexp = PasswordPolicy.REGEX, message = PasswordPolicy.MESSAGE)
        String newPassword) {
}
