package com.learnai.auth;

/** Preuve de travail d'inscription absente, invalide, expirée ou déjà utilisée : 400. */
public class InvalidRegistrationProofException extends RuntimeException {

    public static final String MESSAGE = "The sign-up check failed or expired. Please try again.";

    public InvalidRegistrationProofException() {
        super(MESSAGE);
    }
}
