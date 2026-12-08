package com.learnai.mail;

import java.time.Duration;

/**
 * Email de réinitialisation du mot de passe en ANGLAIS, sans date (repli des anciens appels) : texte de
 * {@code messages_en.properties} ({@link EmailTemplates#passwordReset}, story #117). Pur, testable.
 */
public final class PasswordResetEmail {

    private static final EmailTemplates TEMPLATES = EmailTemplates.standalone();

    public static final String SUBJECT = TEMPLATES.text("email.passwordReset.subject", EmailContext.ENGLISH);

    private PasswordResetEmail() {
    }

    /** Validité par défaut du lien ({@code PASSWORD_RESET_TTL}). */
    public static final Duration DEFAULT_VALIDITY = Duration.ofHours(1);

    public static String body(String link) {
        return body(link, DEFAULT_VALIDITY);
    }

    /** @param validity durée de validité du lien (configuration) */
    public static String body(String link, Duration validity) {
        return TEMPLATES.passwordReset(link, validity, EmailContext.ENGLISH).body();
    }
}
