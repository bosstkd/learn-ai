package com.learnai.mail;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Email en attente d'envoi (collection {@code email_outbox}). Supprimé dès qu'il est remis au serveur SMTP, après
 * la dernière tentative, ou par l'index TTL à l'expiration de son lien. Le lien (jeton de vérification compris)
 * n'y figure que chiffré ({@code sealedLink}, voir {@link LinkSealer}) : une lecture de la base ne le révèle pas.
 */
@Document(collection = "email_outbox")
public class OutboxEmail {

    /** {@code <type>|<adresse>} : au plus un email de chaque type en attente par adresse. */
    @Id
    private String id;

    private EmailKind kind;

    @Indexed(name = "ix_email_outbox_to")
    private String to;

    /** Lien chiffré (AES-GCM, données associées = {@code _id}) ; jamais le lien en clair. */
    private String sealedLink;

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

    /** Story #117 : langue du destinataire ({@code fr}|{@code en}, absente = anglais). */
    private String locale;

    /** Story #117 : fuseau du destinataire (dates de l'email ; absent = UTC). */
    private String timeZone;

    /** Story #32 : nombre écrit dans l'email (cartes dues d'un rappel de révision), absent sinon. */
    private Integer count;

    /** Story #62 : série de jours d'apprentissage écrite dans un rappel, absente sinon. */
    private Integer streak;

    /** Story #146 : page de désinscription d'un rappel, chiffrée (données associées = {@code _id|unsubscribe}). */
    private String sealedUnsubscribeLink;

    /** Story #147 : leçon en cours d'un rappel, chiffrée (données associées = {@code _id|course}). */
    private String sealedCourseLink;

    protected OutboxEmail() {
    }

    OutboxEmail(OutgoingEmail email, Instant now, LinkSealer sealer) {
        this.id = key(email.kind(), email.to());
        this.kind = email.kind();
        this.to = email.to();
        this.sealedLink = sealer.seal(email.link(), id);
        this.createdAt = now;
        this.nextAttemptAt = now;
        this.expiresAt = email.expiresAt();
        this.locale = email.locale();
        this.timeZone = email.timeZone();
        this.count = email.count();
        this.streak = email.streak();
        this.sealedUnsubscribeLink = email.unsubscribeLink() == null ? null
                : sealer.seal(email.unsubscribeLink(), id + "|unsubscribe");
        this.sealedCourseLink = email.courseLink() == null ? null : sealer.seal(email.courseLink(), id + "|course");
    }

    /** Langue, fuseau et date d'expiration du texte (email mis en file avant la story #117 : anglais, UTC). */
    public EmailContext context() {
        return EmailContext.of(locale, timeZone, expiresAt);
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

    public String getSealedLink() {
        return sealedLink;
    }

    /** Lien en clair, déchiffré au moment de l'envoi. */
    String link(LinkSealer sealer) {
        return sealer.open(sealedLink, id);
    }

    /** Story #146 : page de désinscription en clair (null : autre type, ou rappel mis en file avant #146). */
    String unsubscribeLink(LinkSealer sealer) {
        return sealedUnsubscribeLink == null ? null : sealer.open(sealedUnsubscribeLink, id + "|unsubscribe");
    }

    /** Story #147 : leçon à reprendre en clair (null : autre type, aucune leçon en cours, ou mis en file avant). */
    String courseLink(LinkSealer sealer) {
        return sealedCourseLink == null ? null : sealer.open(sealedCourseLink, id + "|course");
    }

    public String getSealedCourseLink() {
        return sealedCourseLink;
    }

    public String getSealedUnsubscribeLink() {
        return sealedUnsubscribeLink;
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

    public Integer getCount() {
        return count;
    }

    public Integer getStreak() {
        return streak;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }
}
