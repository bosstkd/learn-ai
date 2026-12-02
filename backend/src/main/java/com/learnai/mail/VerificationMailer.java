package com.learnai.mail;

/** Emails liés au compte : lien de confirmation d'adresse, avis « compte existant ». */
public interface VerificationMailer {

    /**
     * Envoie le lien de vérification à {@code to}.
     *
     * @throws MailDeliveryException si l'email n'a pas pu être remis au serveur SMTP
     */
    void sendVerification(String to, String link);

    /**
     * Avertit le titulaire d'un compte déjà vérifié qu'une inscription a été tentée avec son adresse
     * (la réponse de l'API est identique à une inscription normale : pas d'énumération des comptes).
     *
     * @param signInLink lien vers la page de connexion
     * @throws MailDeliveryException si l'email n'a pas pu être remis au serveur SMTP
     */
    void sendAccountExists(String to, String signInLink);
}
