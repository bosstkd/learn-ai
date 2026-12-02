package com.learnai.mail;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Email en attente d'envoi (collection {@code email_outbox}). Supprimé dès qu'il est remis au serveur SMTP, après
 * la dernière tentative, ou par l'index TTL à l'expiration de son lien. Contient le lien en clair (jeton de
 * vérification compris) le temps de l'envoi seulement.
 */
@Document(collection = "email_outbox")
public class OutboxEmail {

    /** {@code <type>|<adresse>} : au plus un email de chaque type en attente par adresse. */
    @Id
    private String id;

    private EmailKind kind;

    @Indexed(name = "ix_email_outbox_to")
    private String to;

    private String link;

    private Instant createdAt;

    /** Tentatives d'envoi échouées. */
    private int attempts;

    /** Prochaine tentative (pendant un envoi : fin du bail de l'instance qui l'a réservé). */
    @Indexed(name = "ix_email_outbox_next_attempt")
    private Instant nextAttemptAt;

    /** Réservation de l'envoi en cours (null sinon) : seule l'instance qui l'a posée finalise l'email. */
    private String claim;

    private String lastError;

    @Indexed(name = "ttl_email_outbox", expireAfter = "0s")
    private Instant expiresAt;

    protected OutboxEmail() {
    }

    OutboxEmail(OutgoingEmail email, Instant now) {
        this.id = key(email.kind(), email.to());
        this.kind = email.kind();
        this.to = email.to();
        this.link = email.link();
        this.createdAt = now;
        this.nextAttemptAt = now;
        this.expiresAt = email.expiresAt();
    }

    static String key(EmailKind kind, String to) {
        return kind.name() + "|" + to;
    }

    public String getId() {
        return id;
    }

    public EmailKind getKind() {
        return kind;
    }

    public String getTo() {
        return to;
    }

    public String getLink() {
        return link;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public int getAttempts() {
        return attempts;
    }

    public Instant getNextAttemptAt() {
        return nextAttemptAt;
    }

    public String getClaim() {
        return claim;
    }

    public String getLastError() {
        return lastError;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }
}
