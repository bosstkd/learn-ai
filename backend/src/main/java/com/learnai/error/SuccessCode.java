package com.learnai.error;

/**
 * Codes STABLES des messages de SUCCÈS renvoyés par l'API (story #117, même mécanisme que {@link ErrorCode}) :
 * corps {@code {code, message}} ({@code ApiMessage}) ; le front affiche {@code success.<CODE>} dans la langue active.
 * Exportés avec les codes d'erreur et contrôlés de la même façon.
 */
public enum SuccessCode {

    /** Renvoi du lien de confirmation demandé (réponse identique que le compte existe ou non). */
    AUTH_VERIFICATION_RESENT("If this account still needs to be confirmed, a new link is on its way."),
    /** Lien de réinitialisation demandé (réponse identique que le compte existe ou non). */
    AUTH_PASSWORD_RESET_REQUESTED("If an account uses this address, a link to choose a new password is on its way."),
    /** Story #146 : rappels de révision désactivés par le lien de l'email. */
    REVIEW_REMINDERS_UNSUBSCRIBED("You will no longer receive review reminders.");

    private final String message;

    SuccessCode(String message) {
        this.message = message;
    }

    public String message() {
        return message;
    }
}
