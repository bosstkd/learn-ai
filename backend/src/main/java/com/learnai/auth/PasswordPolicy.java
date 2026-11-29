package com.learnai.auth;

/** Règle de mot de passe partagée : au moins 8 caractères, dont une lettre et un chiffre. */
public final class PasswordPolicy {

    public static final String REGEX = "^(?=.*\\p{L})(?=.*\\d).{8,}$";
    public static final String MESSAGE =
            "Password must contain at least 8 characters, including a letter and a digit.";
    /** Limite de BCrypt : seuls les 72 premiers octets sont pris en compte. */
    public static final int MAX_BYTES = 72;

    private PasswordPolicy() {
    }
}
