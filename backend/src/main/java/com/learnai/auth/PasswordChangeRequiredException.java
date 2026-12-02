package com.learnai.auth;

/**
 * Identifiants corrects mais mot de passe antérieur à la règle actuelle ({@link PasswordPolicy}, par exemple
 * 10 ou 11 caractères) : aucune session n'est ouverte tant qu'il n'est pas changé (403,
 * {@code POST /api/auth/change-password}).
 */
public class PasswordChangeRequiredException extends RuntimeException {

    public PasswordChangeRequiredException() {
        super("Your password no longer meets our security rules. Please choose a new one to continue.");
    }
}
