package com.learnai.auth;

/** Adresse publique refusée (400, {@code errors.url}). */
public class InvalidPublicAddressException extends RuntimeException {

    public InvalidPublicAddressException() {
        super("Invalid public address.");
    }
}
