package com.learnai.auth;

/** Règle de mot de passe partagée : au moins 12 caractères, dont une lettre et un chiffre. */
public final class PasswordPolicy {

    public static final String REGEX = "^(?=.*\\p{L})(?=.*\\d).{12,}$";
    public static final String MESSAGE =
            "Password must contain at least 12 characters, including a letter and a digit.";
    public static final int MIN_LENGTH = 12;
    /** Limite de BCrypt : seuls les 72 premiers octets sont pris en compte. */
    public static final int MAX_BYTES = 72;
    /**
     * Version de la règle, enregistrée sur le compte quand un mot de passe est reconnu conforme
     * ({@code User.passwordPolicyVersion}) : 1 = ancienne règle (10 caractères), 2 = règle actuelle (story #49).
     * Toute règle plus stricte doit incrémenter cette version ET ajouter une migration qui ferme les sessions des
     * comptes non revérifiés (voir {@link UncheckedPasswordSessionsMigration}).
     */
    public static final int VERSION = 2;

    private static final java.util.regex.Pattern COMPILED = java.util.regex.Pattern.compile(REGEX);

    /**
     * Vrai si le mot de passe respecte la règle actuelle. Sert aussi à la connexion : un compte créé avec une
     * règle plus faible (10 ou 11 caractères) doit changer de mot de passe avant d'ouvrir une session.
     */
    public static boolean isCompliant(String password) {
        return password != null && COMPILED.matcher(password).matches()
                && password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length <= MAX_BYTES;
    }

    private PasswordPolicy() {
    }
}
