package com.learnai.mail;

/**
 * Contenu (en anglais) de l'avis envoyé quand quelqu'un tente de créer un compte avec l'adresse d'un compte
 * existant et vérifié. Pur, testable.
 */
public final class AccountExistsEmail {

    public static final String SUBJECT = "You already have a learn AI account";

    private AccountExistsEmail() {
    }

    public static String body(String signInLink) {
        return """
                Someone (probably you) tried to create a learn AI account with this email address, \
                but an account already exists.

                You can sign in here:

                %s

                If you forgot your password, contact the administrator of the application.

                If it was not you, you can ignore this email: your account has not been changed.
                """.formatted(signInLink);
    }
}
