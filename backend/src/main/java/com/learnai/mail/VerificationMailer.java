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
     * Story #117 : même email dans la langue et le fuseau du destinataire ({@link EmailContext}) ; par défaut =
     * version anglaise (implémentations qui n'écrivent pas de texte : journal, tests).
     */
    default void sendVerification(String to, String link, EmailContext context) {
        sendVerification(to, link);
    }

    /**
     * Avertit le titulaire d'un compte déjà vérifié qu'une inscription a été tentée avec son adresse
     * (la réponse de l'API est identique à une inscription normale : pas d'énumération des comptes).
     *
     * @param appUrl adresse publique de l'application ({@code APP_PUBLIC_URL}) : l'email propose la page de
     *               connexion et la page « mot de passe oublié » ({@link AccountExistsEmail})
     * @throws MailDeliveryException si l'email n'a pas pu être remis au serveur SMTP
     */
    void sendAccountExists(String to, String appUrl);

    /** Story #117 : dans la langue du destinataire (voir {@link #sendVerification(String, String, EmailContext)}). */
    default void sendAccountExists(String to, String appUrl, EmailContext context) {
        sendAccountExists(to, appUrl);
    }

    /**
     * Envoie le lien de réinitialisation du mot de passe (usage unique, durée limitée) à {@code to}.
     *
     * @throws MailDeliveryException si l'email n'a pas pu être remis au serveur SMTP
     */
    void sendPasswordReset(String to, String link);

    /** Story #117 : dans la langue du destinataire (voir {@link #sendVerification(String, String, EmailContext)}). */
    default void sendPasswordReset(String to, String link, EmailContext context) {
        sendPasswordReset(to, link);
    }

    /**
     * Story #32 : rappel de révision des flashcards, dans la langue et le fuseau du destinataire.
     *
     * @param link     page de révision ({@link EmailLinks#reviews}) ; le lien du profil (désactiver les rappels,
     *                 changer l'heure) en est déduit ({@link EmailTemplates#reviewReminderLinks})
     * @param dueCount cartes dues au moment de la détection
     * @throws MailDeliveryException si l'email n'a pas pu être remis au serveur SMTP
     */
    void sendReviewReminder(String to, String link, int dueCount, EmailContext context);

    /**
     * Alerte à l'exploitant (email perdu, plafond global atteint ; voir {@link MailAlerts}).
     *
     * @throws MailDeliveryException si l'email n'a pas pu être remis au serveur SMTP
     */
    void sendOperatorAlert(String to, String text);
}
