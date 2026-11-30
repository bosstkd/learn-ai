package com.learnai.auth;

/** Règle de mot de passe partagée : au moins 12 caractères, dont une lettre et un chiffre. */
public final class PasswordPolicy {

    public static final String REGEX = "^(?=.*\\p{L})(?=.*\\d).{12,}$";
    public static final String MESSAGE =
            "Password must contain at least 12 characters, including a letter and a digit.";
    public static final int MIN_LENGTH = 12;
    /** Limite de BCrypt : seuls les 72 premiers octets sont pris en compte. */
    public static final int MAX_BYTES = 72;

    private PasswordPolicy() {
    }
}
