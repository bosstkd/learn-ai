package com.learnai.mail;

/**
 * Contenu (en anglais) de l'avis envoyé quand quelqu'un tente de créer un compte avec l'adresse d'un compte
 * existant et vérifié : lien de connexion ET lien « mot de passe oublié » (réinitialisation en libre-service).
 * Pur, testable.
 */
public final class AccountExistsEmail {

    public static final String SUBJECT = "You already have a learn AI account";

    private AccountExistsEmail() {
    }

    /**
     * @param appUrl adresse publique de l'application (se termine par « / ») ; un ancien lien de connexion
     *               ({@code .../login}, email mis en file avant l'ajout de la réinitialisation) est accepté
     */
    public static String body(String appUrl) {
        String base = appUrl.endsWith("login") ? appUrl.substring(0, appUrl.length() - "login".length()) : appUrl;
        base = base.endsWith("/") ? base : base + "/";
        return """
                Someone (probably you) tried to create a learn AI account with this email address, \
                but an account already exists.

                You can sign in here:

                %s

                If you forgot your password, choose a new one here:

                %s

                If it was not you, you can ignore this email: your account has not been changed.
                """.formatted(base + "login", base + "forgot-password");
    }
}
