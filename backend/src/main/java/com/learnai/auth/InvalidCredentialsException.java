package com.learnai.auth;

/** Identifiants refusés. Le message ne précise jamais lequel des champs est faux. */
public class InvalidCredentialsException extends RuntimeException {

    public static final String MESSAGE = "Invalid email or password.";

    public InvalidCredentialsException() {
        super(MESSAGE);
    }
}
