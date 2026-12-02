package com.learnai.mail;

/** Envoi de l'email contenant le lien de confirmation d'adresse. */
public interface VerificationMailer {

    /**
     * Envoie le lien de vérification à {@code to}.
     *
     * @throws MailDeliveryException si l'email n'a pas pu être remis au serveur SMTP
     */
    void sendVerification(String to, String link);
}
