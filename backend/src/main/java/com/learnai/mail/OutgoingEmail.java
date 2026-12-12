package com.learnai.mail;

import java.time.Instant;

/**
 * Email à envoyer : {@code link} est le lien porté par l'email ; {@code expiresAt} = date au-delà de laquelle
 * l'envoi n'a plus de sens (expiration du lien) : l'email est alors abandonné sans être envoyé.
 * Story #117 : {@code locale} ({@code fr}|{@code en} du profil, {@code null} = anglais) et {@code timeZone} (fuseau
 * effectif de l'apprenant, {@code null} = UTC) fixent la langue et les dates du texte ; constructeur 4 arguments =
 * sans (anglais). Story #32 : {@code count} = nombre écrit dans l'email (cartes dues d'un rappel de révision),
 * {@code null} pour les autres ; constructeur 6 arguments = sans. Story #146 : {@code unsubscribeLink} = page de
 * désinscription en un clic d'un rappel ({@link EmailLinks#unsubscribe}, stockée chiffrée comme le lien), null pour
 * les autres ; constructeur 7 arguments = sans. Story #147 : {@code courseLink} = leçon en cours à reprendre
 * ({@link EmailLinks#course}) écrite dans un rappel, null sinon (stockée chiffrée) ; constructeur 8 arguments = sans.
 * Story #62 : {@code streak} = série de jours d'apprentissage écrite dans un rappel (null sinon) ; constructeur
 * 9 arguments = sans.
 */
public record OutgoingEmail(EmailKind kind, String to, String link, Instant expiresAt, String locale,
                            String timeZone, Integer count, String unsubscribeLink, String courseLink,
                            Integer streak) {

    public OutgoingEmail(EmailKind kind, String to, String link, Instant expiresAt, String locale,
                         String timeZone, Integer count, String unsubscribeLink, String courseLink) {
        this(kind, to, link, expiresAt, locale, timeZone, count, unsubscribeLink, courseLink, null);
    }

    public OutgoingEmail(EmailKind kind, String to, String link, Instant expiresAt, String locale,
                         String timeZone, Integer count, String unsubscribeLink) {
        this(kind, to, link, expiresAt, locale, timeZone, count, unsubscribeLink, null);
    }

    public OutgoingEmail(EmailKind kind, String to, String link, Instant expiresAt, String locale,
                         String timeZone, Integer count) {
        this(kind, to, link, expiresAt, locale, timeZone, count, null, null, null);
    }

    public OutgoingEmail(EmailKind kind, String to, String link, Instant expiresAt) {
        this(kind, to, link, expiresAt, null, null, null, null, null, null);
    }

    public OutgoingEmail(EmailKind kind, String to, String link, Instant expiresAt, String locale,
                         String timeZone) {
        this(kind, to, link, expiresAt, locale, timeZone, null, null, null);
    }

    /** Langue, fuseau et date d'expiration écrits dans l'email. */
    public EmailContext context() {
        return EmailContext.of(locale, timeZone, expiresAt);
    }
}
