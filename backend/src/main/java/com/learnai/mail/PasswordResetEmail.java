package com.learnai.mail;

/** Contenu (en anglais) de l'email de réinitialisation du mot de passe. Pur, testable. */
public final class PasswordResetEmail {

    public static final String SUBJECT = "Reset your password - learn AI";

    private PasswordResetEmail() {
    }

    public static String body(String link) {
        return """
                Someone (probably you) asked to reset the password of your learn AI account.

                Choose a new password here:

                %s
                %s
                This link can be used once and expires in 1 hour. Once your password is changed, \
                every session on your other devices is closed.

                If you did not ask for it, you can ignore this email: your password has not been changed.
                """.formatted(link, EmailCode.paragraph(link,
                "the page reset-password (link \"Enter the code from the email\" after asking for a new password)"));
    }
}
