package com.learnai.auth;

/** Identifiants corrects mais adresse email pas encore confirmée : connexion refusée (403). */
public class EmailNotVerifiedException extends RuntimeException {

    public EmailNotVerifiedException() {
        super("Please confirm your email address before signing in. Check your inbox for the verification link.");
    }
}
