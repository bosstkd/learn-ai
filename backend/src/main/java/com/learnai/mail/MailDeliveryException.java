package com.learnai.mail;

/** L'email n'a pas pu être transmis au serveur SMTP. */
public class MailDeliveryException extends RuntimeException {

    public MailDeliveryException(String message, Throwable cause) {
        super(message, cause);
    }
}
