package com.learnai.auth;

import com.learnai.user.UserLocales;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record RegisterRequest(
        @NotBlank(message = "Email is required.")
        @Email(message = "Please enter a valid email address.")
        @Size(max = 254, message = "Email must not exceed 254 characters.")
        String email,

        @NotBlank(message = "Password is required.")
        @Size(min = PasswordPolicy.MIN_LENGTH, max = PasswordPolicy.MAX_BYTES,
                message = "Password must be between 12 and 72 characters.")
        @Pattern(regexp = PasswordPolicy.REGEX, message = PasswordPolicy.MESSAGE)
        String password,

        /** Preuve de travail (obligatoire si REGISTER_POW_DIFFICULTY > 0). */
        @Valid RegistrationProof proof,

        /** Story #117 : langue de l'interface au moment de l'inscription (facultative) : langue des emails. */
        @Pattern(regexp = UserLocales.PATTERN, message = "Choose fr or en.")
        String locale) {

    public RegisterRequest(String email, String password) {
        this(email, password, null, null);
    }

    public RegisterRequest(String email, String password, RegistrationProof proof) {
        this(email, password, proof, null);
    }

    public RegisterRequest {
        email = email == null ? null : email.trim();
    }
}
