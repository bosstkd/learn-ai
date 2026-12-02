package com.learnai.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Nouveau mot de passe choisi depuis le lien reçu par email ({@code token}). */
public record ResetPasswordRequest(
        @NotBlank(message = "The reset link is incomplete.") String token,
        @NotBlank(message = "New password is required.")
        @Size(min = PasswordPolicy.MIN_LENGTH, max = PasswordPolicy.MAX_BYTES,
                message = "Password must be between 12 and 72 characters.")
        @Pattern(regexp = PasswordPolicy.REGEX, message = PasswordPolicy.MESSAGE)
        String newPassword) {
}
