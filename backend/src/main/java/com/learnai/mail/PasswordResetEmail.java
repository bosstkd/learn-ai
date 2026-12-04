package com.learnai.mail;

import java.time.Duration;

/** Contenu (en anglais) de l'email de réinitialisation du mot de passe. Pur, testable. */
public final class PasswordResetEmail {

    public static final String SUBJECT = "Reset your password - learn AI";

    private PasswordResetEmail() {
    }

    /** Validité par défaut du lien ({@code PASSWORD_RESET_TTL}). */
    public static final Duration DEFAULT_VALIDITY = Duration.ofHours(1);

    public static String body(String link) {
        return body(link, DEFAULT_VALIDITY);
    }

    /** @param validity durée de validité du lien (configuration), écrite par {@link LinkValidity} */
    public static String body(String link, Duration validity) {
        return """
                Someone (probably you) asked to reset the password of your learn AI account.

                Choose a new password here:

                %s
                %s
                This link can be used once and expires in %s. Once your password is changed, \
                every session on your other devices is closed.

                If you did not ask for it, you can ignore this email: your password has not been changed.
                """.formatted(link, EmailCode.paragraph(link,
                "the page reset-password (link \"Enter the code from the email\" after asking for a new password)"),
                LinkValidity.describe(validity));
    }
}
