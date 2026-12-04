package com.learnai.mail;

/**
 * File d'envoi des emails : la requête HTTP n'attend jamais le serveur SMTP. L'email est enregistré
 * ({@code email_outbox}) puis envoyé en arrière-plan, avec nouvelles tentatives en cas d'échec
 * (voir {@link EmailOutbox}).
 */
public interface MailQueue {

    /**
     * Met l'email en file d'envoi. Un email du même type déjà en attente pour la même adresse est remplacé
     * (son lien est périmé).
     *
     * @return {@code false} si l'email n'a pas pu être enregistré (il ne sera pas envoyé)
     */
    boolean enqueue(OutgoingEmail email);

    /** Abandonne les emails en attente pour cette adresse (email confirmé, compte supprimé). */
    void cancel(String to);
}
