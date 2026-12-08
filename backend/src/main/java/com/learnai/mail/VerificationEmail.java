package com.learnai.mail;

import java.time.Duration;

/**
 * Email de vérification en ANGLAIS, sans date (repli des anciens appels) : texte de {@code messages_en.properties}
 * ({@link EmailTemplates#verification}, story #117 ; la version localisée est envoyée par
 * {@link SmtpVerificationMailer}). Pur, testable.
 */
public final class VerificationEmail {

    private static final EmailTemplates TEMPLATES = EmailTemplates.standalone();

    public static final String SUBJECT = TEMPLATES.text("email.verification.subject", EmailContext.ENGLISH);

    private VerificationEmail() {
    }

    /** Validité par défaut du lien ({@code EMAIL_VERIFICATION_TTL}). */
    public static final Duration DEFAULT_VALIDITY = Duration.ofDays(1);

    public static String body(String link) {
        return body(link, DEFAULT_VALIDITY);
    }

    /** @param validity durée de validité du lien (configuration) */
    public static String body(String link, Duration validity) {
        return TEMPLATES.verification(link, validity, EmailContext.ENGLISH).body();
    }
}
