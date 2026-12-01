package com.learnai.auth;

/** Lien de vérification inconnu, déjà utilisé ou expiré. */
public class InvalidVerificationTokenException extends RuntimeException {

    public InvalidVerificationTokenException() {
        super("This verification link is invalid or has expired.");
    }
}
