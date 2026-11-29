package com.learnai.auth;

public class EmailAlreadyUsedException extends RuntimeException {

    public EmailAlreadyUsedException() {
        super("An account already exists with this email address.");
    }
}
