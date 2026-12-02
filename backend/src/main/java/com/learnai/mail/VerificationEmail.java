package com.learnai.mail;

/** Contenu (en anglais, comme l'interface) de l'email de vérification. Pur, testable. */
public final class VerificationEmail {

    public static final String SUBJECT = "Confirm your email address - learn AI";

    private VerificationEmail() {
    }

    public static String body(String link) {
        return """
                Welcome to learn AI!

                Please confirm your email address to activate your account:

                %s

                This link can be used once and expires in 24 hours. If it has expired, \
                request a new one from the sign-in page.

                If you did not create an account, you can ignore this email.
                """.formatted(link);
    }
}
