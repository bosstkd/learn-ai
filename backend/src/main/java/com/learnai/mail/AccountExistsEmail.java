package com.learnai.mail;

/**
 * Avis « un compte existe déjà » en ANGLAIS (repli des anciens appels) : texte de {@code messages_en.properties}
 * ({@link EmailTemplates#accountExists}, story #117) : lien de connexion ET lien « mot de passe oublié ». Pur.
 */
public final class AccountExistsEmail {

    private static final EmailTemplates TEMPLATES = EmailTemplates.standalone();

    public static final String SUBJECT = TEMPLATES.text("email.accountExists.subject", EmailContext.ENGLISH);

    private AccountExistsEmail() {
    }

    /**
     * @param appUrl adresse publique de l'application (se termine par « / ») ; un ancien lien de connexion
     *               ({@code .../login}, email mis en file avant l'ajout de la réinitialisation) est accepté
     */
    public static String body(String appUrl) {
        return TEMPLATES.accountExists(appUrl, EmailContext.ENGLISH).body();
    }
}
