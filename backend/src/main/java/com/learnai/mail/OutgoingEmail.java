package com.learnai.mail;

import java.time.Instant;

/**
 * Email à envoyer : {@code link} est le lien porté par l'email ; {@code expiresAt} = date au-delà de laquelle
 * l'envoi n'a plus de sens (expiration du lien) : l'email est alors abandonné sans être envoyé.
 */
public record OutgoingEmail(EmailKind kind, String to, String link, Instant expiresAt) {
}
