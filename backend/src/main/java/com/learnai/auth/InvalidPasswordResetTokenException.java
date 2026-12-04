package com.learnai.auth;

/** Lien de réinitialisation du mot de passe inconnu, déjà utilisé ou expiré (400). */
public class InvalidPasswordResetTokenException extends RuntimeException {

    public InvalidPasswordResetTokenException() {
        super("This password reset link is invalid or has expired.");
    }
}
