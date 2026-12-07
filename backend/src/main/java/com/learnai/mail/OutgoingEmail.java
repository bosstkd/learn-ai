package com.learnai.mail;

import java.time.Instant;

/**
 * Email à envoyer : {@code link} est le lien porté par l'email ; {@code expiresAt} = date au-delà de laquelle
 * l'envoi n'a plus de sens (expiration du lien) : l'email est alors abandonné sans être envoyé.
 * Story #117 : {@code locale} ({@code fr}|{@code en} du profil, {@code null} = anglais) et {@code timeZone} (fuseau
 * effectif de l'apprenant, {@code null} = UTC) fixent la langue et les dates du texte ; constructeur 4 arguments =
 * sans (anglais).
 */
public record OutgoingEmail(EmailKind kind, String to, String link, Instant expiresAt, String locale,
                            String timeZone) {

    public OutgoingEmail(EmailKind kind, String to, String link, Instant expiresAt) {
        this(kind, to, link, expiresAt, null, null);
    }

    /** Langue, fuseau et date d'expiration écrits dans l'email. */
    public EmailContext context() {
        return EmailContext.of(locale, timeZone, expiresAt);
    }
}
