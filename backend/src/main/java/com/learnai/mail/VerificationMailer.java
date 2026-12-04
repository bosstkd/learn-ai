package com.learnai.mail;

/**
 * Emails liés au compte (lien de confirmation d'adresse, avis « compte existant », lien de réinitialisation du mot
 * de passe) et alertes d'exploitation.
 */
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
     * @param appUrl adresse publique de l'application ({@code APP_PUBLIC_URL}) : l'email propose la page de
     *               connexion et la page « mot de passe oublié » ({@link AccountExistsEmail})
     * @throws MailDeliveryException si l'email n'a pas pu être remis au serveur SMTP
     */
    void sendAccountExists(String to, String appUrl);

    /**
     * Envoie le lien de réinitialisation du mot de passe (usage unique, durée limitée) à {@code to}.
     *
     * @throws MailDeliveryException si l'email n'a pas pu être remis au serveur SMTP
     */
    void sendPasswordReset(String to, String link);

    /**
     * Alerte à l'exploitant (email perdu, plafond global atteint ; voir {@link MailAlerts}).
     *
     * @throws MailDeliveryException si l'email n'a pas pu être remis au serveur SMTP
     */
    void sendOperatorAlert(String to, String text);
}
