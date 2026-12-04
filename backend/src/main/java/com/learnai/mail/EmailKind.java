package com.learnai.mail;

/** Nature d'un email de la file d'envoi (détermine le gabarit utilisé à l'envoi). */
public enum EmailKind {
    /** Lien de confirmation d'adresse ({@link VerificationMailer#sendVerification}). */
    VERIFICATION,
    /** Avis « un compte existe déjà » ({@link VerificationMailer#sendAccountExists}). */
    ACCOUNT_EXISTS,
    /** Lien de réinitialisation du mot de passe ({@link VerificationMailer#sendPasswordReset}). */
    PASSWORD_RESET,
    /** Alerte à l'exploitant ({@link VerificationMailer#sendOperatorAlert}) : {@code link} porte le texte. */
    OPERATOR_ALERT
}
