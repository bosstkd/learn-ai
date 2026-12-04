package com.learnai.auth;

/** Mot de passe refusé (400) ; {@code field} = champ concerné dans {@code ApiError.errors}. */
public class InvalidPasswordException extends RuntimeException {

    private final String field;

    public InvalidPasswordException(String message) {
        this("password", message);
    }

    public InvalidPasswordException(String field, String message) {
        super(message);
        this.field = field;
    }

    public String getField() {
        return field;
    }
}
